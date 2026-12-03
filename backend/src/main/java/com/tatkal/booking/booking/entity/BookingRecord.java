package com.tatkal.booking.booking.entity;

import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

/**
 * The immutable booking ledger (blueprint section 3): every successful, failed
 * or waitlisted booking lands here exactly once.
 *
 * <p>{@code bookingRequestId} is the IDEMPOTENCY KEY (Day 18): the Kafka consumer
 * uses the unique constraint to guarantee that a redelivered message never
 * creates a second ledger row.</p>
 */
@Entity
@Table(name = "booking_records")
public class BookingRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String pnr;

    @Column(name = "booking_request_id", nullable = false, unique = true, length = 36)
    private String bookingRequestId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "train_id", nullable = false)
    private Long trainId;

    @Column(name = "inventory_id")
    private Long inventoryId;

    @Column(name = "travel_date", nullable = false)
    private LocalDate travelDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "coach_class", nullable = false, length = 10)
    private CoachClass coachClass;

    @Enumerated(EnumType.STRING)
    @Column(name = "quota_type", nullable = false, length = 20)
    private QuotaType quotaType;

    @Column(name = "boarding_station", length = 10)
    private String boardingStation;

    @Column(name = "alighting_station", length = 10)
    private String alightingStation;

    @Column(nullable = false)
    private int seats;


    @Column(precision = 10, scale = 2)
    private BigDecimal fare;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected BookingRecord() {
    }

    public BookingRecord(String pnr, String bookingRequestId, Long userId, Long trainId,
                         Long inventoryId, LocalDate travelDate, CoachClass coachClass,
                         QuotaType quotaType, String boardingStation, String alightingStation,
                         int seats, BigDecimal fare,
                         BookingStatus status, String failureReason) {
        this.pnr = pnr;
        this.bookingRequestId = bookingRequestId;
        this.userId = userId;
        this.trainId = trainId;
        this.inventoryId = inventoryId;
        this.travelDate = travelDate;
        this.coachClass = coachClass;
        this.quotaType = quotaType;
        this.boardingStation = boardingStation;
        this.alightingStation = alightingStation;
        this.seats = seats;
        this.fare = fare;
        this.status = status;
        this.failureReason = failureReason;
    }


    public Long getId() {
        return id;
    }

    public String getPnr() {
        return pnr;
    }

    public String getBookingRequestId() {
        return bookingRequestId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getTrainId() {
        return trainId;
    }

    public Long getInventoryId() {
        return inventoryId;
    }

    public LocalDate getTravelDate() {
        return travelDate;
    }

    public CoachClass getCoachClass() {
        return coachClass;
    }

    public QuotaType getQuotaType() {
        return quotaType;
    }

    public String getBoardingStation() {
        return boardingStation;
    }

    public void setBoardingStation(String boardingStation) {
        this.boardingStation = boardingStation;
    }

    public String getAlightingStation() {
        return alightingStation;
    }

    public void setAlightingStation(String alightingStation) {
        this.alightingStation = alightingStation;
    }

    public int getSeats() {
        return seats;
    }





    public BigDecimal getFare() {
        return fare;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public void setStatus(BookingStatus status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
