package com.tatkal.booking.booking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.entity.BookingStatus;
import com.tatkal.booking.booking.repository.BookingRepository;
import com.tatkal.booking.booking.service.BookingStrategy;
import com.tatkal.booking.common.exception.BusinessException;
import com.tatkal.booking.common.utils.PnrUtils;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.service.InventoryService;
import com.tatkal.booking.inventory.service.SeatCounterService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class TatkalBookingStrategy implements BookingStrategy {

    private static final Logger log = LoggerFactory.getLogger(TatkalBookingStrategy.class);

    private final SeatCounterService seatCounterService;
    private final InventoryService inventoryService;
    private final BookingRepository bookingRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.booking-requests}")
    private String bookingRequestsTopic;

    public TatkalBookingStrategy(SeatCounterService seatCounterService,
                                 InventoryService inventoryService,
                                 BookingRepository bookingRepository,
                                 KafkaTemplate<String, String> kafkaTemplate,
                                 ObjectMapper objectMapper) {
        this.seatCounterService = seatCounterService;
        this.inventoryService = inventoryService;
        this.bookingRepository = bookingRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public QuotaType quotaType() {
        return QuotaType.TATKAL;
    }

    @Override
    public BookingResponseDto book(BookingRequestDto request, Long userId) {
        List<Integer> segments = inventoryService.resolveSegments(
                request.trainId(), request.boardingStation(), request.alightingStation());

        boolean reserved = seatCounterService.tryReserveSegments(
                request.trainId(), request.travelDate(), request.coachClass(), segments, request.seats());
        if (!reserved) {
            throw new BusinessException("Tatkal quota sold out for this train/coach/date");
        }

        BookingRecord pending = null;
        try {
            for (int seg : segments) {
                inventoryService.ensurePartition(request.trainId(), request.travelDate(),
                        request.coachClass(), QuotaType.TATKAL, seg);
            }
            TrainInventory inventory = inventoryService.requirePartition(
                    request.trainId(), request.travelDate(), request.coachClass(),
                    QuotaType.TATKAL, segments.get(0));

            String bookingRequestId = UUID.randomUUID().toString();
            pending = new BookingRecord(
                    PnrUtils.generatePnr(),
                    bookingRequestId,
                    userId,
                    request.trainId(),
                    inventory.getId(),
                    request.travelDate(),
                    request.coachClass(),
                    QuotaType.TATKAL,
                    request.boardingStation(),
                    request.alightingStation(),
                    request.seats(),
                    inventory.getFare().multiply(BigDecimal.valueOf(request.seats())),
                    BookingStatus.PENDING,
                    null);
            bookingRepository.save(pending);

            final BookingRecord pendingRef = pending;
            final List<Integer> segs = segments;
            kafkaTemplate.send(bookingRequestsTopic, String.valueOf(request.trainId()),
                            objectMapper.writeValueAsString(BookingResponseDto.from(pending, true, "Queued")))
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Failed to publish booking {} to Kafka", pendingRef.getPnr(), ex);
                            seatCounterService.releaseSegments(request.trainId(), request.travelDate(),
                                    request.coachClass(), segs, request.seats());
                            try {
                                pendingRef.setStatus(BookingStatus.FAILED);
                                pendingRef.setFailureReason("Kafka publish failed: " + ex.getMessage());
                                bookingRepository.save(pendingRef);
                            } catch (Exception dbEx) {
                                log.error("Failed to mark booking {} FAILED after publish error",
                                        pendingRef.getPnr(), dbEx);
                            }
                        }
                    });

            return BookingResponseDto.from(pending, true, "Booking queued for confirmation (Tatkal)");
        } catch (Exception ex) {
            seatCounterService.releaseSegments(request.trainId(), request.travelDate(),
                    request.coachClass(), segments, request.seats());
            if (pending != null) {
                try {
                    pending.setStatus(BookingStatus.FAILED);
                    pending.setFailureReason("Queueing failed: " + ex.getMessage());
                    bookingRepository.save(pending);
                } catch (Exception dbEx) {
                    log.error("Failed to mark booking FAILED after queueing error", dbEx);
                }
            }
            throw new BusinessException("Could not queue Tatkal booking - please retry", ex);
        }
    }
}
