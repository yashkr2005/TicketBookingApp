package com.tatkal.booking.inventory.service;

import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.repository.TrainInventoryRepository;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class SeatCounterService {

    private static final Logger log = LoggerFactory.getLogger(SeatCounterService.class);

    private final RedissonClient redisson;
    private final TrainInventoryRepository inventoryRepository;
    private final StringRedisTemplate redisTemplate;

    public SeatCounterService(RedissonClient redisson,
                              TrainInventoryRepository inventoryRepository,
                              StringRedisTemplate redisTemplate) {
        this.redisson = redisson;
        this.inventoryRepository = inventoryRepository;
        this.redisTemplate = redisTemplate;
    }

    public static String key(Long trainId, LocalDate date, CoachClass coachClass, QuotaType quota, int segmentIndex) {
        return "seats:" + trainId + ":" + date + ":" + coachClass + ":" + quota + ":" + segmentIndex;
    }

    public static String key(Long trainId, LocalDate date, CoachClass coachClass, QuotaType quota) {
        return key(trainId, date, coachClass, quota, 0);
    }

    public boolean tryReserve(Long trainId, LocalDate date, CoachClass coachClass, int seats) {
        return tryReserveSegments(trainId, date, coachClass, List.of(0), seats);
    }

    public void release(Long trainId, LocalDate date, CoachClass coachClass, int seats) {
        releaseSegments(trainId, date, coachClass, List.of(0), seats);
    }

    public long getAvailable(Long trainId, LocalDate date, CoachClass coachClass) {
        return getAvailable(trainId, date, coachClass, 0);
    }

    public void syncFromDb(Long trainId, LocalDate date, CoachClass coachClass) {
        syncFromDb(trainId, date, coachClass, 0);
    }

    public boolean tryReserveSegments(Long trainId, LocalDate date, CoachClass coachClass, List<Integer> segments, int seats) {
        List<String> keys = segments.stream()
                .map(s -> key(trainId, date, coachClass, QuotaType.TATKAL, s)).toList();

        for (int s : segments) {
            RAtomicLong counter = redisson.getAtomicLong(key(trainId, date, coachClass, QuotaType.TATKAL, s));
            initializeIfNeeded(counter, trainId, date, coachClass, s);
        }

        StringBuilder script = new StringBuilder();
        script.append("local seats = tonumber(ARGV[1]) ");
        script.append("for i, k in ipairs(KEYS) do ");
        script.append("  local v = tonumber(redis.call('GET', k) or 0) ");
        script.append("  if v < seats then return 0 end ");
        script.append("end ");
        script.append("for i, k in ipairs(KEYS) do redis.call('DECRBY', k, seats) end ");
        script.append("return 1");

        org.springframework.data.redis.core.script.DefaultRedisScript<Long> redisScript =
                new org.springframework.data.redis.core.script.DefaultRedisScript<>();
        redisScript.setScriptText(script.toString());
        redisScript.setResultType(Long.class);

        Long result = redisTemplate.execute(redisScript, keys, String.valueOf(seats));
        return result != null && result == 1L;
    }

    public void releaseSegments(Long trainId, LocalDate date, CoachClass coachClass, List<Integer> segments, int seats) {
        for (int s : segments) {
            RAtomicLong counter = redisson.getAtomicLong(key(trainId, date, coachClass, QuotaType.TATKAL, s));
            counter.addAndGet(seats);
        }
    }

    public long getAvailable(Long trainId, LocalDate date, CoachClass coachClass, int segmentIndex) {
        RAtomicLong counter = redisson.getAtomicLong(key(trainId, date, coachClass, QuotaType.TATKAL, segmentIndex));
        initializeIfNeeded(counter, trainId, date, coachClass, segmentIndex);
        return counter.get();
    }

    public void syncFromDb(Long trainId, LocalDate date, CoachClass coachClass, int segmentIndex) {
        inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaTypeAndSegmentIndex(
                        trainId, date, coachClass, QuotaType.TATKAL, segmentIndex)
                .ifPresent(inventory -> {
                    RAtomicLong counter = redisson.getAtomicLong(
                            key(trainId, date, coachClass, QuotaType.TATKAL, segmentIndex));
                    counter.set(inventory.getSeatsAvailable());
                    expireAtDayEnd(counter, date);
                    log.debug("Synced Tatkal counter for train {} {} seg {} to {}",
                            trainId, date, segmentIndex, inventory.getSeatsAvailable());
                });
    }

    private void initializeIfNeeded(RAtomicLong counter, Long trainId, LocalDate date, CoachClass coachClass, int segmentIndex) {
        if (counter.isExists()) {
            return;
        }
        inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaTypeAndSegmentIndex(
                        trainId, date, coachClass, QuotaType.TATKAL, segmentIndex)
                .map(TrainInventory::getSeatsAvailable)
                .ifPresent(count -> {
                    counter.compareAndSet(0, count);
                    expireAtDayEnd(counter, date);
                });
    }

    private void expireAtDayEnd(RAtomicLong counter, LocalDate date) {
        Duration ttl = Duration.ofDays(1).plusHours(6);
        counter.expire(ttl);
    }
}
