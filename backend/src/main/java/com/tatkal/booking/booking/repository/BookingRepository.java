package com.tatkal.booking.booking.repository;

import com.tatkal.booking.booking.entity.BookingRecord;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface BookingRepository extends JpaRepository<BookingRecord, Long> {

    Optional<BookingRecord> findByPnr(String pnr);

    /** Idempotency check (Day 18): has this request already been recorded? */
    Optional<BookingRecord> findByBookingRequestId(String bookingRequestId);

    List<BookingRecord> findByUserIdOrderByCreatedAtDesc(Long userId);
}
