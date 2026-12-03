package com.tatkal.booking.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Partitioned seat quota (blueprint section 3): one row per
 * (train, travel_date, coach_class, quota_type). No global counter per train,
 * so General and Tatkal never contend on the same row.
 *
 * <p>{@code @Version} backs JPA optimistic locking for the synchronous
 * General booking path: concurrent writers on the same row trigger
 * {@code OptimisticLockingFailureException} instead of double-selling seats.</p>
 */
@Entity
@Table(name = "train_inventory",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_inventory_partition",
                columnNames = {"train_id", "travel_date", "coach_class", "quota_type", "segment_index"}))
public class TrainInventory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_id", nullable = false)
    private Train train;

    @Column(name = "travel_date", nullable = false)
    private LocalDate travelDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "coach_class", nullable = false, length = 10)
    private CoachClass coachClass;

    @Enumerated(EnumType.STRING)
    @Column(name = "quota_type", nullable = false, length = 20)
    private QuotaType quotaType;

    @Column(name = "segment_index", nullable = false)
    private int segmentIndex;

    @Column(name = "seats_available", nullable = false)
    private int seatsAvailable;


    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal fare;

    @Version
    @Column(nullable = false)
    private Long version;

    protected TrainInventory() {
    }

    public TrainInventory(Train train, LocalDate travelDate, CoachClass coachClass,
                          QuotaType quotaType, int seatsAvailable, BigDecimal fare) {
        this(train, travelDate, coachClass, quotaType, 0, seatsAvailable, fare);
    }

    public TrainInventory(Train train, LocalDate travelDate, CoachClass coachClass,
                          QuotaType quotaType, int segmentIndex, int seatsAvailable, BigDecimal fare) {
        this.train = train;
        this.travelDate = travelDate;
        this.coachClass = coachClass;
        this.quotaType = quotaType;
        this.segmentIndex = segmentIndex;
        this.seatsAvailable = seatsAvailable;
        this.fare = fare;
    }


    public Long getId() {
        return id;
    }

    public Train getTrain() {
        return train;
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

    public int getSegmentIndex() {
        return segmentIndex;
    }

    public void setSegmentIndex(int segmentIndex) {
        this.segmentIndex = segmentIndex;
    }

    public int getSeatsAvailable() {
        return seatsAvailable;
    }


    public void setSeatsAvailable(int seatsAvailable) {
        this.seatsAvailable = seatsAvailable;
    }

    public BigDecimal getFare() {
        return fare;
    }

    public Long getVersion() {
        return version;
    }
}