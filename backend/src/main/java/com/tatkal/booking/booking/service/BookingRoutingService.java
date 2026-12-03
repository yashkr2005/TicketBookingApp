package com.tatkal.booking.booking.service;

import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.entity.BookingRecord;
import com.tatkal.booking.booking.repository.BookingRepository;
import com.tatkal.booking.common.exception.BusinessException;
import com.tatkal.booking.common.exception.ResourceNotFoundException;
import com.tatkal.booking.common.utils.SecurityUtils;
import com.tatkal.booking.inventory.entity.QuotaType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Booking Facade (blueprint Day 20): the single entry point for all bookings.
 * Routes each request to the correct {@link BookingStrategy} based on its quota,
 * so adding a new quota (e.g. LADIES, PREMIUM_TATKAL) is a new @Service only -
 * no changes here.
 */
@Service
public class BookingRoutingService {

    private final Map<QuotaType, BookingStrategy> strategies;
    private final BookingRepository bookingRepository;

    public BookingRoutingService(List<BookingStrategy> strategyList, BookingRepository bookingRepository) {
        Map<QuotaType, BookingStrategy> map = new EnumMap<>(QuotaType.class);
        for (BookingStrategy strategy : strategyList) {
            map.put(strategy.quotaType(), strategy);
        }
        this.strategies = Map.copyOf(map);
        this.bookingRepository = bookingRepository;
    }

    public BookingResponseDto book(BookingRequestDto request) {
        BookingStrategy strategy = strategies.get(request.quotaType());
        if (strategy == null) {
            throw new BusinessException("Unsupported quota type: " + request.quotaType());
        }
        return strategy.book(request, SecurityUtils.getCurrentUserId());
    }

    @Transactional(readOnly = true)
    public BookingResponseDto getBookingByPnr(String pnr) {
        BookingRecord record = bookingRepository.findByPnr(pnr)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "pnr", pnr));
        // Ownership check: a user may only read their own bookings unless they are an admin.
        Long currentUserId = SecurityUtils.getCurrentUserId();
        if (!record.getUserId().equals(currentUserId) && !SecurityUtils.isAdmin()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "You are not allowed to view this booking");
        }
        boolean accepted = record.getStatus() == com.tatkal.booking.booking.entity.BookingStatus.PENDING;
        return BookingResponseDto.from(record, accepted, null);
    }

    @Transactional(readOnly = true)
    public List<BookingResponseDto> getMyBookings() {
        return bookingRepository.findByUserIdOrderByCreatedAtDesc(SecurityUtils.getCurrentUserId())
                .stream()
                .map(record -> BookingResponseDto.from(record, false, null))
                .toList();
    }
}
