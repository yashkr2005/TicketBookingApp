package com.tatkal.booking.inventory.service;

import com.tatkal.booking.common.exception.ResourceNotFoundException;
import com.tatkal.booking.inventory.dto.SeatAvailabilityResponseDto;
import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.Station;
import com.tatkal.booking.inventory.entity.Train;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.entity.TrainStop;

import com.tatkal.booking.inventory.repository.StationRepository;
import com.tatkal.booking.inventory.repository.TrainInventoryRepository;
import com.tatkal.booking.inventory.repository.TrainRepository;
import com.tatkal.booking.inventory.repository.TrainStopRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seat inventory operations across the partitioned quota rows.
 * Partitions are created lazily on first access using configurable defaults.
 */
@Service
public class InventoryService {

    private final TrainRepository trainRepository;
    private final TrainInventoryRepository inventoryRepository;
    private final SeatCounterService seatCounterService;
    private final TrainStopRepository trainStopRepository;
    private final StationRepository stationRepository;


    @Value("${app.inventory.default-seats.general}")
    private int defaultGeneralSeats;

    @Value("${app.inventory.default-seats.tatkal}")
    private int defaultTatkalSeats;

    @Value("${app.inventory.default-fare.SL}")
    private BigDecimal fareSl;

    @Value("${app.inventory.default-fare.THREE_A}")
    private BigDecimal fareThreeA;

    @Value("${app.inventory.default-fare.TWO_A}")
    private BigDecimal fareTwoA;

    @Value("${app.inventory.default-fare.ONE_A}")
    private BigDecimal fareOneA;

    @Value("${app.inventory.tatkal-surge-multiplier}")
    private BigDecimal tatkalSurgeMultiplier;

    public InventoryService(TrainRepository trainRepository,
                            TrainInventoryRepository inventoryRepository,
                            SeatCounterService seatCounterService,
                            TrainStopRepository trainStopRepository,
                            StationRepository stationRepository) {
        this.trainRepository = trainRepository;
        this.inventoryRepository = inventoryRepository;
        this.seatCounterService = seatCounterService;
        this.trainStopRepository = trainStopRepository;
        this.stationRepository = stationRepository;
    }


    /**
     * Availability for every (coach, quota) partition of a train on a date.
     * Tatkal availability is served from the live Redis counter; General from the DB row.
     */
    @Transactional
    public List<SeatAvailabilityResponseDto> getAvailability(Long trainId, LocalDate date) {
        requireTrain(trainId);
        return java.util.Arrays.stream(CoachClass.values())
                .flatMap(coach -> java.util.Arrays.stream(QuotaType.values())
                        .map(quota -> availability(trainId, date, coach, quota)))
                .toList();
    }

    @Transactional
    public SeatAvailabilityResponseDto availability(Long trainId, LocalDate date,
                                                    CoachClass coachClass, QuotaType quotaType) {
        requireTrain(trainId);
        ensureAllSegments(trainId, date, coachClass, quotaType);
        if (quotaType == QuotaType.TATKAL) {
            long min = Long.MAX_VALUE;
            List<TrainInventory> segs = inventoryRepository.findAllByTrainIdAndTravelDateAndCoachClassAndQuotaType(
                    trainId, date, coachClass, quotaType);
            for (TrainInventory inv : segs) {
                long live = seatCounterService.getAvailable(trainId, date, coachClass, inv.getSegmentIndex());
                min = Math.min(min, live);
            }
            if (min == Long.MAX_VALUE) min = 0;
            TrainInventory first = segs.isEmpty() ? ensurePartition(trainId, date, coachClass, quotaType)
                    : segs.get(0);
            return new SeatAvailabilityResponseDto(trainId, date, coachClass, quotaType,
                    (int) min, first.getFare(), "REDIS");
        }
        int min = Integer.MAX_VALUE;
        List<TrainInventory> segs = inventoryRepository.findAllByTrainIdAndTravelDateAndCoachClassAndQuotaType(
                trainId, date, coachClass, quotaType);
        for (TrainInventory inv : segs) {
            min = Math.min(min, inv.getSeatsAvailable());
        }
        if (min == Integer.MAX_VALUE) min = 0;
        TrainInventory first = segs.isEmpty() ? ensurePartition(trainId, date, coachClass, quotaType)
                : segs.get(0);
        return new SeatAvailabilityResponseDto(trainId, date, coachClass, quotaType,
                min, first.getFare(), "DB");
    }


    /**
     * Returns the (train, date, coach, quota) row, creating it with configured
     * defaults if missing. Safe under concurrency via the unique partition constraint.
     */
    @Transactional
    public TrainInventory ensurePartition(Long trainId, LocalDate date,
                                          CoachClass coachClass, QuotaType quotaType) {
        Train train = requireTrain(trainId);
        return inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaType(trainId, date, coachClass, quotaType)
                .orElseGet(() -> createPartition(train, date, coachClass, quotaType));
    }

    public TrainInventory requirePartition(Long trainId, LocalDate date,
                                           CoachClass coachClass, QuotaType quotaType) {
        return inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaType(trainId, date, coachClass, quotaType)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Inventory partition", "train=" + trainId + ",date=" + date
                                + ",coach=" + coachClass + ",quota=" + quotaType, ""));
    }

    /** Get-or-create the partition row for a specific segment. */
    @Transactional
    public TrainInventory ensurePartition(Long trainId, LocalDate date, CoachClass coachClass,
                                          QuotaType quotaType, int segmentIndex) {
        Train train = requireTrain(trainId);
        return inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaTypeAndSegmentIndex(
                        trainId, date, coachClass, quotaType, segmentIndex)
                .orElseGet(() -> createPartition(train, date, coachClass, quotaType, segmentIndex));
    }

    /** Resolve the segment indices consumed by a journey between two stations. */
    public List<Integer> resolveSegments(Long trainId, String boardingStation, String alightingStation) {
        Train train = requireTrain(trainId);
        List<TrainStop> stops = trainStopRepository.findByTrainOrderByStopSequenceAsc(train);
        if (stops == null || stops.size() < 2) {
            // Legacy single-segment train (no route/stops model): whole journey = segment 0.
            return List.of(0);
        }
        int boardingIdx = 0;
        int alightingIdx = stops.size() - 1;
        if (boardingStation != null && !boardingStation.isBlank()) {
            for (int i = 0; i < stops.size(); i++) {
                Station st = stops.get(i).getStation();
                if (st != null && (boardingStation.equalsIgnoreCase(st.getCode())
                        || boardingStation.equalsIgnoreCase(st.getCity()))) {
                    boardingIdx = i;
                    break;
                }
            }
        }
        if (alightingStation != null && !alightingStation.isBlank()) {
            for (int i = stops.size() - 1; i >= 0; i--) {
                Station st = stops.get(i).getStation();
                if (st != null && (alightingStation.equalsIgnoreCase(st.getCode())
                        || alightingStation.equalsIgnoreCase(st.getCity()))) {
                    alightingIdx = i;
                    break;
                }
            }
        }
        if (alightingIdx <= boardingIdx) {
            alightingIdx = Math.min(stops.size() - 1, boardingIdx + 1);
        }
        List<Integer> segments = new java.util.ArrayList<>();
        for (int i = boardingIdx; i < alightingIdx; i++) {
            segments.add(i);
        }
        if (segments.isEmpty()) {
            segments.add(0);
        }
        return segments;
    }

    /** Ensure inventory rows exist for every segment of a train for the given date/coach/quota. */
    @Transactional
    public void ensureAllSegments(Long trainId, LocalDate date, CoachClass coachClass, QuotaType quotaType) {
        Train train = requireTrain(trainId);
        List<TrainStop> stops = trainStopRepository.findByTrainOrderByStopSequenceAsc(train);
        int segmentCount = (stops == null || stops.size() < 2) ? 1 : stops.size() - 1;
        for (int i = 0; i < segmentCount; i++) {
            ensurePartition(trainId, date, coachClass, quotaType, i);
        }
    }

    /** Require partition for a specific segment. */
    public TrainInventory requirePartition(Long trainId, LocalDate date, CoachClass coachClass,
                                          QuotaType quotaType, int segmentIndex) {
        return inventoryRepository
                .findByTrainIdAndTravelDateAndCoachClassAndQuotaTypeAndSegmentIndex(
                        trainId, date, coachClass, quotaType, segmentIndex)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Inventory partition", "train=" + trainId + ",date=" + date
                                + ",coach=" + coachClass + ",quota=" + quotaType
                                + ",segment=" + segmentIndex, ""));
    }

    /** Persists a modified inventory row (triggers the @Version optimistic check). */
    public TrainInventory saveInventory(TrainInventory inventory) {
        return inventoryRepository.save(inventory);
    }


    private TrainInventory createPartition(Train train, LocalDate date, CoachClass coachClass, QuotaType quotaType) {
        return createPartition(train, date, coachClass, quotaType, 0);
    }

    private TrainInventory createPartition(Train train, LocalDate date, CoachClass coachClass,
                                           QuotaType quotaType, int segmentIndex) {
        int seats = quotaType == QuotaType.TATKAL ? defaultTatkalSeats : defaultGeneralSeats;
        BigDecimal fare = baseFare(coachClass);
        if (quotaType == QuotaType.TATKAL) {
            fare = fare.multiply(tatkalSurgeMultiplier).setScale(2, RoundingMode.HALF_UP);
        }
        return inventoryRepository.save(
                new TrainInventory(train, date, coachClass, quotaType, segmentIndex, seats, fare));
    }


    private BigDecimal baseFare(CoachClass coachClass) {
        return switch (coachClass) {
            case SL -> fareSl;
            case THREE_A -> fareThreeA;
            case TWO_A -> fareTwoA;
            case ONE_A -> fareOneA;
        };
    }

    private Train requireTrain(Long trainId) {
        return trainRepository.findById(trainId)
                .orElseThrow(() -> new ResourceNotFoundException("Train", "id", trainId));
    }
}