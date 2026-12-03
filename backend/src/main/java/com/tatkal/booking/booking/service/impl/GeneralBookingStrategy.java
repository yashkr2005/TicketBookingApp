package com.tatkal.booking.booking.service.impl;

import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.entity.BookingStatus;
import com.tatkal.booking.booking.repository.BookingRepository;
import com.tatkal.booking.booking.service.BookingStrategy;
import com.tatkal.booking.common.exception.BusinessException;
import com.tatkal.booking.common.utils.PnrUtils;
import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.TrainInventory;
import com.tatkal.booking.inventory.service.InventoryService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GeneralBookingStrategy implements BookingStrategy {

    private final InventoryService inventoryService;
    private final BookingRepository bookingRepository;

    public GeneralBookingStrategy(InventoryService inventoryService, BookingRepository bookingRepository) {
        this.inventoryService = inventoryService;
        this.bookingRepository = bookingRepository;
    }

    @Override
    public QuotaType quotaType() {
        return QuotaType.GENERAL;
    }

    @Override
    @Transactional
    public BookingResponseDto book(BookingRequestDto request, Long userId) {
        List<Integer> segments = inventoryService.resolveSegments(
                request.trainId(), request.boardingStation(), request.alightingStation());

        // Ensure partitions exist for every consumed segment.
        for (int seg : segments) {
            inventoryService.ensurePartition(request.trainId(), request.travelDate(),
                    request.coachClass(), QuotaType.GENERAL, seg);
        }

        // Load all consumed segment partitions and verify availability on each.
        List<TrainInventory> partitions = new java.util.ArrayList<>();
        for (int seg : segments) {
            TrainInventory inv = inventoryService.requirePartition(
                    request.trainId(), request.travelDate(), request.coachClass(),
                    QuotaType.GENERAL, seg);
            if (inv.getSeatsAvailable() < request.seats()) {
                throw new BusinessException("Train is fully booked for GENERAL quota on segment " + seg
                        + ". " + inv.getSeatsAvailable() + " seat(s) remain.");
            }
            partitions.add(inv);
        }

        // Decrement every consumed segment atomically within the transaction.
        for (TrainInventory inv : partitions) {
            inv.setSeatsAvailable(inv.getSeatsAvailable() - request.seats());
            inventoryService.saveInventory(inv);
        }

        TrainInventory first = partitions.get(0);
        BookingRecord record = new BookingRecord(
                PnrUtils.generatePnr(),
                UUID.randomUUID().toString(),
                userId,
                request.trainId(),
                first.getId(),
                request.travelDate(),
                request.coachClass(),
                QuotaType.GENERAL,
                request.boardingStation(),
                request.alightingStation(),
                request.seats(),
                first.getFare().multiply(BigDecimal.valueOf(request.seats())),
                BookingStatus.CONFIRMED,
                null);
        bookingRepository.save(record);

        return BookingResponseDto.from(record, false, "Booking confirmed");
    }
}
