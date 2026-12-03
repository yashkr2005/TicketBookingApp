package com.tatkal.booking.booking.controller;

import com.tatkal.booking.booking.dto.BookingRequestDto;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import com.tatkal.booking.booking.service.BookingRoutingService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Booking endpoints. The quotaType inside the request decides the architectural
 * path: GENERAL -> synchronous 200/409; TATKAL -> 202 Accepted with async confirmation.
 */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingRoutingService bookingRoutingService;

    public BookingController(BookingRoutingService bookingRoutingService) {
        this.bookingRoutingService = bookingRoutingService;
    }

    @PostMapping
    public ResponseEntity<BookingResponseDto> book(@Valid @RequestBody BookingRequestDto request) {
        BookingResponseDto response = bookingRoutingService.book(request);
        HttpStatus status = response.accepted() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{pnr}")
    public ResponseEntity<BookingResponseDto> getByPnr(@PathVariable String pnr) {
        return ResponseEntity.ok(bookingRoutingService.getBookingByPnr(pnr));
    }

    @GetMapping
    public ResponseEntity<List<BookingResponseDto>> myBookings() {
        return ResponseEntity.ok(bookingRoutingService.getMyBookings());
    }
}