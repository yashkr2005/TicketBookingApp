package com.tatkal.booking.inventory.entity;

import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.entity.BookingStatus;
import com.tatkal.booking.booking.repository.BookingRepository;
import com.tatkal.booking.booking.service.BookingRoutingService;
import com.tatkal.booking.common.exception.BusinessException;
import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.Train;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.repository.TrainInventoryRepository;
import com.tatkal.booking.inventory.repository.TrainRepository;
import com.tatkal.booking.inventory.service.SeatCounterService;
import com.tatkal.booking.user.entity.User;
import com.tatkal.booking.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Thundering-herd flood tests for the two booking architectures
 * (blueprint Days 7 / 14 / 21 - correctness under flood, not just throughput).
 *
 * <p>Runs against the LIVE Docker stack (Postgres, Redis, Kafka via
 * {@code docker compose up}), because the properties under test are
 * fundamentally integration properties: optimistic-locking races, atomic
 * Redis decrements, and Kafka consumer idempotency. Needs the dev profile
 * defaults (localhost:5432 / 6379 / 9094), so start compose first, then:</p>
 *
 * <pre>
 * mvn -Dtest=TatkalFlashSaleFloodTest -Dtatkal.flood.test=true test
 * </pre>
 *
 * <p>Opt-in via system property so a plain {@code mvn test} in CI stays green
 * without infrastructure. Each test uses a dedicated train + far-future date
 * and cleans everything up afterwards.</p>
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "tatkal.flood.test", matches = "(?i)true")
@TestPropertySource(properties = {
        // Flood of threads needs headroom in the pool; dev default is only 10.
        "spring.datasource.primary.hikari.maximum-pool-size=30",
        "spring.datasource.primary.hikari.minimum-idle=5",
        // Isolate the test consumer: its own group + latest offset so stray
        // topic traffic (manual testing, DLQ redeliveries) can never pollute the drain.
        "spring.kafka.consumer.group-id=tatkal-booking-flood-test",
        "spring.kafka.consumer.auto-offset-reset=latest"
})
class TatkalFlashSaleFloodTest {

    private static final LocalDate FLOOD_DATE = LocalDate.of(2030, 6, 15);
    private static final long DRAIN_DEADLINE_MS = 90_000;

    @Autowired
    private BookingRoutingService routingService;
    @Autowired
    private BookingRepository bookingRepository;
    @Autowired
    private TrainRepository trainRepository;
    @Autowired
    private TrainInventoryRepository inventoryRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private RedissonClient redisson;

    private Train floodTrain;
    private final List<Long> floodUserIds = new ArrayList<>();

    @AfterEach
    void cleanupFloodData() {
        for (Long userId : floodUserIds) {
            try {
                bookingRepository.findByUserIdOrderByCreatedAtDesc(userId)
                        .forEach(r -> bookingRepository.deleteById(r.getId()));
            } catch (Exception ignored) {
                // best effort: never mask the test result
            }
            userRepository.deleteById(userId);
        }
        floodUserIds.clear();
        if (floodTrain != null) {
            inventoryRepository.findByTrainIdAndTravelDate(floodTrain.getId(), FLOOD_DATE)
                    .forEach(inv -> inventoryRepository.deleteById(inv.getId()));
            redisson.getAtomicLong(
                            SeatCounterService.key(floodTrain.getId(), FLOOD_DATE, CoachClass.SL, QuotaType.TATKAL))
                    .delete();
            trainRepository.deleteById(floodTrain.getId());
            floodTrain = null;
        }
        SecurityContextHolder.clearContext();
    }

    // ------------------------------------------------------------------
    // Path A: synchronous General booking under a thread burst.
    // 10 seats, 15 racers -> optimistic locking must serialize them so
    // exactly 10 succeed and the rest are rejected. NEVER oversold.
    // ------------------------------------------------------------------
    @Test
    void generalBookingSurvivesConcurrentFloodWithoutOverselling() throws Exception {
        int capacity = 10;
        int threads = 15;
        setupFloodPartition(QuotaType.GENERAL, capacity);
        List<Long> users = createFloodUsers(threads);

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        ConcurrentLinkedQueue<BookingResponseDto> confirmed = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<String> rejections = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<String> unexpected = new ConcurrentLinkedQueue<>();
        AtomicInteger finished = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            final long userId = users.get(i);
            final String email = "flood-general-" + i + "-" + System.nanoTime() + "@tatkal.test";
            pool.submit(() -> {
                ready.countDown();
                try {
                    go.await(30, TimeUnit.SECONDS);
                    runAs(userId, email, () -> {
                        try {
                            confirmed.add(routingService.book(floodRequest(QuotaType.GENERAL)));
                        } catch (OptimisticLockingFailureException raceLost) {
                            // Correct optimistic-locking behavior is "first committer wins".
                            // Real clients retry on 409 - so does this flood: re-read and
                            // re-attempt until seats run out. Progress is guaranteed
                            // (each round commits at least one winner).
                            confirmGeneralSeatWithRetry(userId, confirmed, rejections, unexpected);
                        } catch (BusinessException soldOut) {
                            rejections.add(soldOut.getMessage());
                        } catch (Exception e) {
                            unexpected.add(e.getClass().getSimpleName() + ": " + e.getMessage());
                        }
                    });
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    unexpected.add("interrupted");
                } finally {
                    finished.incrementAndGet();
                    SecurityContextHolder.clearContext();
                }
                return null;
            });
        }

        assertTrue(ready.await(30, TimeUnit.SECONDS), "flood threads never got ready");
        go.countDown(); // thundering herd starts here
        pool.shutdown();
        assertTrue(pool.awaitTermination(120, TimeUnit.SECONDS), "flood threads did not finish");
        assertEquals(threads, finished.get());

        int confirmedSeats = confirmed.stream().mapToInt(BookingResponseDto::seats).sum();
        TrainInventory after = inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaType(
                        floodTrain.getId(), FLOOD_DATE, CoachClass.SL, QuotaType.GENERAL)
                .orElseThrow();

        System.out.printf("[GENERAL FLOOD] capacity=%d confirmed=%d rejected=%d unexpected=%d remaining=%d%n",
                capacity, confirmed.size(), rejections.size(), unexpected.size(), after.getSeatsAvailable());

        assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);
        assertEquals(capacity, confirmed.size(), "exactly the capacity must confirm");
        assertEquals(capacity, confirmedSeats, "sum of seats must equal capacity (no dup rows)");
        assertEquals(0, after.getSeatsAvailable(), "inventory must be fully drained");
        assertEquals(threads, confirmed.size() + rejections.size());
    }

    // ------------------------------------------------------------------
    // Path B: Tatkal fast path under a thread burst.
    // 50 seats, 100 racers -> the atomic Redis gate must accept exactly 50
    // (instant 202s) and reject 50 BEFORE touching Kafka/DB. The live Kafka
    // worker then drains all 50; none may stay PENDING, none confirm twice.
    // ------------------------------------------------------------------
    @Test
    void tatkalBookingSurvivesConcurrentFloodWithoutOverselling() throws Exception {
        int capacity = 50;
        int threads = 100;
        setupFloodPartition(QuotaType.TATKAL, capacity);
        List<Long> users = createFloodUsers(threads);

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        // Pool MUST be >= thread count: every task counts down `ready` before
        // blocking on `go`; an undersized pool deadlocks the start gate forever.
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        ConcurrentLinkedQueue<BookingResponseDto> accepted = new ConcurrentLinkedQueue<>();
        AtomicInteger rejected = new AtomicInteger();
        ConcurrentLinkedQueue<String> unexpected = new ConcurrentLinkedQueue<>();
        AtomicInteger finished = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            final long userId = users.get(i);
            final String email = "flood-tatkal-" + i + "-" + System.nanoTime() + "@tatkal.test";
            pool.submit(() -> {
                ready.countDown();
                try {
                    go.await(30, TimeUnit.SECONDS);
                    runAs(userId, email, () -> {
                        try {
                            BookingResponseDto response = routingService.book(floodRequest(QuotaType.TATKAL));
                            if (response.accepted() && response.status() == BookingStatus.PENDING) {
                                accepted.add(response);
                            } else {
                                unexpected.add("unexpected fast-path answer: " + response.status());
                            }
                        } catch (BusinessException soldOut) {
                            rejected.incrementAndGet(); // expected: quota exhausted in Redis
                        } catch (Exception e) {
                            unexpected.add(e.getClass().getSimpleName() + ": " + e.getMessage());
                        }
                    });
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    unexpected.add("interrupted");
                } finally {
                    finished.incrementAndGet();
                    SecurityContextHolder.clearContext();
                }
                return null;
            });
        }

        assertTrue(ready.await(30, TimeUnit.SECONDS), "flood threads never got ready");
        long burstStart = System.currentTimeMillis();
        go.countDown(); // thundering herd starts here
        pool.shutdown();
        assertTrue(pool.awaitTermination(120, TimeUnit.SECONDS), "flood threads did not finish");
        assertEquals(threads, finished.get());
        long burstMs = System.currentTimeMillis() - burstStart;

        System.out.printf("[TATKAL FLOOD] burst of %d answered in %dms: accepted=%d rejected=%d unexpected=%d%n",
                threads, burstMs, accepted.size(), rejected.get(), unexpected.size());

        // Fast-path gate must be EXACT: every seat taken, every extra racer rejected.
        assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);
        assertEquals(capacity, accepted.size(),
                "Redis gate must accept exactly the capacity, no more no less");
        assertEquals(threads, accepted.size() + rejected.get());

        // Slow path: drain until every accepted PNR leaves PENDING (live Kafka consumer).
        long deadline = System.currentTimeMillis() + DRAIN_DEADLINE_MS;
        int confirmed = 0;
        int failed = 0;
        for (BookingResponseDto dto : accepted) {
            BookingRecord record = awaitFinalState(dto.bookingRequestId(), deadline);
            if (record.getStatus() == BookingStatus.CONFIRMED) {
                confirmed++;
            } else if (record.getStatus() == BookingStatus.FAILED) {
                failed++;
            } else {
                fail("PNR " + dto.pnr() + " stuck in " + record.getStatus());
            }
        }

        TrainInventory after = inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaType(
                        floodTrain.getId(), FLOOD_DATE, CoachClass.SL, QuotaType.TATKAL)
                .orElseThrow();
        System.out.printf("[TATKAL FLOOD] drained: confirmed=%d failed=%d remaining_inventory=%d%n",
                confirmed, failed, after.getSeatsAvailable());

        assertEquals(0, failed, "in this isolated partition the drain must confirm everything");
        assertEquals(capacity, confirmed, "every accepted seat must confirm exactly once");
        assertEquals(0, after.getSeatsAvailable());
    }

    private void confirmGeneralSeatWithRetry(long userId, ConcurrentLinkedQueue<BookingResponseDto> confirmed,
                                            ConcurrentLinkedQueue<String> rejections,
                                            ConcurrentLinkedQueue<String> unexpected) {
        int attempts = 0;
        while (attempts < 50) {
            attempts++;
            try {
                confirmed.add(routingService.book(floodRequest(QuotaType.GENERAL)));
                return;
            } catch (OptimisticLockingFailureException raceLost) {
                // retry until a commit lands or seats run out
            } catch (BusinessException soldOut) {
                rejections.add(soldOut.getMessage());
                return;
            } catch (Exception e) {
                unexpected.add(e.getClass().getSimpleName() + ": " + e.getMessage());
                return;
            }
        }
    }


    private BookingRequestDto floodRequest(QuotaType quota) {
        return new BookingRequestDto(floodTrain.getId(), FLOOD_DATE, CoachClass.SL, quota, 1, null, null);
    }


    private BookingRecord awaitFinalState(String bookingRequestId, long deadline) {
        while (System.currentTimeMillis() < deadline) {
            var record = bookingRepository.findByBookingRequestId(bookingRequestId).orElse(null);
            if (record != null && record.getStatus() != BookingStatus.PENDING) {
                return record;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("drain wait interrupted");
            }
        }
        fail("PNR for request " + bookingRequestId + " still PENDING after drain timeout");
        throw new IllegalStateException("unreachable");
    }

    /** Same authentication shape as JwtAuthenticationFilter: email principal + user id in details. */
    private static void runAs(Long userId, String email, Runnable action) {
        var auth = new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        auth.setDetails(userId);
        SecurityContextHolder.getContext().setAuthentication(auth);
        action.run();
    }

    private void setupFloodPartition(QuotaType quota, int capacity) {
        Train train = new Train();
        train.setTrainNumber("FLD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        train.setName("Flood Test Express");
        train.setSource("Floodville");
        train.setDestination("Loadburg");
        train.setDepartureTime(LocalDateTime.of(2030, 6, 15, 10, 0));
        train.setArrivalTime(LocalDateTime.of(2030, 6, 15, 18, 0));
        floodTrain = trainRepository.save(train);
        inventoryRepository.save(new TrainInventory(
                floodTrain, FLOOD_DATE, CoachClass.SL, quota, capacity, new BigDecimal("100.00")));
    }

    private List<Long> createFloodUsers(int count) {
        List<Long> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            User user = new User(
                    "Flood " + i,
                    "flood-" + System.nanoTime() + "-" + i + "@tatkal.test",
                    "900000000" + (i % 10),
                    passwordEncoder.encode("flood-secret"));
            ids.add(userRepository.save(user).getId());
        }
        floodUserIds.addAll(ids);
        return ids;
    }
}
