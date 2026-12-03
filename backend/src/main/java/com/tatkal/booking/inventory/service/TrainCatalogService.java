package com.tatkal.booking.inventory.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tatkal.booking.inventory.dto.TrainResponseDto;
import com.tatkal.booking.inventory.entity.Train;
import com.tatkal.booking.inventory.repository.TrainRepository;
import java.time.Duration;
import java.util.List;
import jakarta.annotation.PostConstruct;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cache-Aside catalog for train master data (blueprint Days 10 & 12).
 *
 * <p>Reads hit Redis first ({@code <1ms}); misses load PostgreSQL once and
 * repopulate the cache with a TTL. The Cache Stampede problem is solved with
 * a per-key Redisson distributed lock + double-checked locking: only ONE
 * thread per cache key hits the database, everyone else either waits for the
 * lock and reads the freshly-populated cache, or (if they failed to acquire)
 * falls through to a plain DB read.</p>
 */
@Service
public class TrainCatalogService {

    private static final Logger log = LoggerFactory.getLogger(TrainCatalogService.class);

    private static final String ROUTE_KEY_PREFIX = "catalog:route:";
    private static final String TRAIN_KEY_PREFIX = "catalog:train:";
    private final Random random = new Random();
    private RBloomFilter<Long> trainIdBloomFilter;
    private boolean bloomEnabled = false;
    private static final String NULL_CACHE_FLAG = "__NULL__";

    private final TrainRepository trainRepository;
    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redisson;
    private final ObjectMapper objectMapper;

    @Value("${app.cache.train-ttl-minutes}")
    private long ttlMinutes;

    public TrainCatalogService(TrainRepository trainRepository,
                               StringRedisTemplate redisTemplate,
                               RedissonClient redisson,
                               ObjectMapper objectMapper) {
        this.trainRepository = trainRepository;
        this.redisTemplate = redisTemplate;
        this.redisson = redisson;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void initBloomFilter() {
        try {
            trainIdBloomFilter = redisson.getBloomFilter("trainIdBloomFilter");
            trainIdBloomFilter.tryInit(10000, 0.01);
            List<Train> trains = trainRepository.findAll();
            for (Train t : trains) {
                trainIdBloomFilter.add(t.getId());
            }
            bloomEnabled = !trains.isEmpty();
            log.info("Train id Bloom Filter initialized with {} entries", trains.size());
        } catch (Exception ex) {
            log.warn("Bloom filter init failed; falling back to DB checks: {}", ex.getMessage());
            bloomEnabled = false;
        }
    }

    /** Cache-aside search by route. */
    @Transactional(readOnly = true)
    public List<TrainResponseDto> searchTrains(String source, String destination) {
        String key = ROUTE_KEY_PREFIX + source.toLowerCase() + ":" + destination.toLowerCase();

        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            List<TrainResponseDto> hit = readList(cached);
            if (hit != null) {
                return hit;
            }
            redisTemplate.delete(key); // evict corrupt entry and fall through
        }

        RLock lock = redisson.getLock("lock:" + key);
        boolean locked = false;
        try {
            // Short wait: if another loader holds the lock, don't pile onto the DB.
            locked = lock.tryLock(2, 10, TimeUnit.SECONDS);
            if (locked) {
                // Double-check: the previous holder may have just populated the cache.
                cached = redisTemplate.opsForValue().get(key);
                if (cached != null) {
                    List<TrainResponseDto> hit = readList(cached);
                    if (hit != null) {
                        return hit;
                    }
                }
                List<TrainResponseDto> fresh = trainRepository
                        .findBySourceIgnoreCaseAndDestinationIgnoreCase(source, destination)
                        .stream().map(this::toDto).toList();
                writeJson(key, fresh);
                return fresh;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

        // Lock not acquired: degrade to a direct DB read rather than failing the request.
        log.debug("Cache lock not acquired for {} - reading DB directly", key);
        return trainRepository.findBySourceIgnoreCaseAndDestinationIgnoreCase(source, destination)
                .stream().map(this::toDto).toList();
    }

    /** Cache-aside lookup of the full catalog. */
    @Transactional(readOnly = true)
    public List<TrainResponseDto> findAllCached() {
        // Simple full-list cache under a fixed key.
        String cached = redisTemplate.opsForValue().get("catalog:trains:all");
        if (cached != null) {
            List<TrainResponseDto> hit = readList(cached);
            if (hit != null) {
                return hit;
            }
        }
        List<TrainResponseDto> fresh = trainRepository.findAll().stream().map(this::toDto).toList();
        writeJson("catalog:trains:all", fresh);
        return fresh;
    }

    /** Cache-aside lookup of a single train by id (avoids loading the whole catalog). */
    @Transactional(readOnly = true)
    public TrainResponseDto getTrainById(Long id) {
        if (id == null) return null;

        // 1. Bloom filter: reject definitely-unknown ids before hitting DB/cache.
        if (bloomEnabled && trainIdBloomFilter != null && !trainIdBloomFilter.contains(id)) {
            return null;
        }

        String key = TRAIN_KEY_PREFIX + id;

        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            if (NULL_CACHE_FLAG.equals(cached)) {
                return null;
            }
            try {
                return objectMapper.readValue(cached, TrainResponseDto.class);
            } catch (Exception ex) {
                redisTemplate.delete(key);
            }
        }

        RLock lock = redisson.getLock("lock:" + key);
        boolean locked = false;
        try {
            locked = lock.tryLock(2, 10, TimeUnit.SECONDS);
            if (locked) {
                cached = redisTemplate.opsForValue().get(key);
                if (cached != null) {
                    if (NULL_CACHE_FLAG.equals(cached)) return null;
                    try {
                        return objectMapper.readValue(cached, TrainResponseDto.class);
                    } catch (Exception ex) {
                        redisTemplate.delete(key);
                    }
                }
                Train train = trainRepository.findById(id).orElse(null);
                if (train == null) {
                    redisTemplate.opsForValue().set(key, NULL_CACHE_FLAG, 60, TimeUnit.SECONDS);
                    return null;
                }
                TrainResponseDto dto = toDto(train);
                writeJson(key, dto);
                return dto;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

        // Lock not acquired: degrade to a direct DB read.
        Train train = trainRepository.findById(id).orElse(null);
        return train == null ? null : toDto(train);
    }

    /** Invalidate catalog entries after an admin change. */
    public void evict(Long trainId) {
        redisTemplate.delete(TRAIN_KEY_PREFIX + trainId);
        redisTemplate.delete("catalog:trains:all");
    }

    private void writeJson(String key, Object value) {
        try {
            long ttl = ttlMinutes * 60 + random.nextInt(60);
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value),
                    Duration.ofSeconds(ttl));
        } catch (Exception ex) {
            log.warn("Failed to write cache key {}: {}", key, ex.getMessage());
        }
    }

    private List<TrainResponseDto> readList(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            log.warn("Corrupt cache entry for list - evicting and refetching: {}", ex.getMessage());
            return null;
        }
    }

    private TrainResponseDto toDto(Train train) {
        return new TrainResponseDto(train.getId(), train.getTrainNumber(), train.getName(),
                train.getSource(), train.getDestination(),
                train.getDepartureTime(), train.getArrivalTime());
    }
}