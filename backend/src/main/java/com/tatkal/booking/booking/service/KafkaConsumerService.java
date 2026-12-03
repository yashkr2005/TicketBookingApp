package com.tatkal.booking.booking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.entity.BookingStatus;
import com.tatkal.booking.booking.repository.BookingRepository;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.service.InventoryService;
import com.tatkal.booking.inventory.service.SeatCounterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;



/**
 * Slow path worker (blueprint Day 17): drains {@code tatkal-bookings} at a safe
 * rate and performs the PostgreSQL writes the fast path deliberately skipped.
 *
 * <p><b>Idempotency (Day 18):</b> if the ledger already contains the
 * {@code bookingRequestId}, the message is a redelivery (node crash / retry) and
 * is acknowledged without side effects.</p>
 *
 * <p><b>DLQ (Day 19):</b> unhandled exceptions propagate; the
 * {@code DefaultErrorHandler} configured in {@code KafkaConfig} retries 3x with
 * 1s back-off, then parks the message in {@code tatkal-bookings.DLT}.</p>
 */
@Service
// API-only pods (APP_WORKER_ENABLED=false) skip the listener entirely.
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaConsumerService {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumerService.class);

    private final BookingRepository bookingRepository;
    private final InventoryService inventoryService;
    private final SeatCounterService seatCounterService;
    private final KafkaProducerService kafkaProducerService;
    private final ObjectMapper objectMapper;

    public KafkaConsumerService(BookingRepository bookingRepository,
                                InventoryService inventoryService,
                                SeatCounterService seatCounterService,
                                KafkaProducerService kafkaProducerService,
                                ObjectMapper objectMapper) {
        this.bookingRepository = bookingRepository;
        this.inventoryService = inventoryService;
        this.seatCounterService = seatCounterService;
        this.kafkaProducerService = kafkaProducerService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${app.kafka.topics.booking-requests}", groupId = "${spring.kafka.consumer.group-id}")
    @Transactional
    public void onBookingRequest(String message) throws Exception {
        BookingResponseDto dto = objectMapper.readValue(message, BookingResponseDto.class);

        // ---- Idempotency gate (Day 18) ----
        // The PENDING ledger row is written by the fast path BEFORE publishing, so a
        // row's existence is not evidence of processing. A row that is no longer PENDING
        // was already finalized by a previous delivery - ack without side effects.
        var existing = bookingRepository.findByBookingRequestId(dto.bookingRequestId());
        if (existing.isPresent() && existing.get().getStatus() != BookingStatus.PENDING) {
            log.info("Duplicate delivery for request {} (already {}) - acking without side effects",
                    dto.bookingRequestId(), existing.get().getStatus());
            return;
        }

        BookingRecord record = existing.orElseThrow(() -> new IllegalStateException(
                "PENDING ledger row missing for request " + dto.bookingRequestId()));

        // Resolve the segments consumed by this booking's journey.
        List<Integer> segments = inventoryService.resolveSegments(
                record.getTrainId(), record.getBoardingStation(), record.getAlightingStation());

        // ---- DB transaction: authoritative seat decrement per segment ----
        boolean available = true;
        for (int seg : segments) {
            TrainInventory inv = inventoryService.requirePartition(
                    record.getTrainId(), record.getTravelDate(), record.getCoachClass(), record.getQuotaType(), seg);
            if (inv.getSeatsAvailable() < record.getSeats()) {
                available = false;
                break;
            }
        }

        if (available) {
            for (int seg : segments) {
                TrainInventory inv = inventoryService.requirePartition(
                        record.getTrainId(), record.getTravelDate(), record.getCoachClass(), record.getQuotaType(), seg);
                inv.setSeatsAvailable(inv.getSeatsAvailable() - record.getSeats());
                inventoryService.saveInventory(inv);
                seatCounterService.syncFromDb(record.getTrainId(), record.getTravelDate(),
                        record.getCoachClass(), seg);
            }
            record.setStatus(BookingStatus.CONFIRMED);
            log.info("Tatkal booking {} CONFIRMED ({} seat(s))", record.getPnr(), record.getSeats());
        } else {
            record.setStatus(BookingStatus.FAILED);
            record.setFailureReason("Quota exhausted before worker processed the request");
            seatCounterService.releaseSegments(record.getTrainId(), record.getTravelDate(),
                    record.getCoachClass(), segments, record.getSeats());
            for (int seg : segments) {
                seatCounterService.syncFromDb(record.getTrainId(), record.getTravelDate(),
                        record.getCoachClass(), seg);
            }
            log.warn("Tatkal booking {} FAILED - quota exhausted at drain time", record.getPnr());
        }


        bookingRepository.save(record);
        kafkaProducerService.sendBookingEvent(BookingResponseDto.from(record, false, null));
    }
}