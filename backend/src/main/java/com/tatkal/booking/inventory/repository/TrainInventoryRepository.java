package com.tatkal.booking.inventory.repository;

import com.tatkal.booking.inventory.entity.CoachClass;
import com.tatkal.booking.inventory.entity.QuotaType;
import com.tatkal.booking.inventory.entity.TrainInventory;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TrainInventoryRepository extends JpaRepository<TrainInventory, Long> {

    Optional<TrainInventory> findByTrainIdAndTravelDateAndCoachClassAndQuotaTypeAndSegmentIndex(
            Long trainId, LocalDate travelDate, CoachClass coachClass, QuotaType quotaType, int segmentIndex);

    // Legacy single-segment lookup (segment 0) kept for backward compatibility.
    Optional<TrainInventory> findByTrainIdAndTravelDateAndCoachClassAndQuotaType(
            Long trainId, LocalDate travelDate, CoachClass coachClass, QuotaType quotaType);

    List<TrainInventory> findAllByTrainIdAndTravelDateAndCoachClassAndQuotaType(
            Long trainId, LocalDate travelDate, CoachClass coachClass, QuotaType quotaType);

    List<TrainInventory> findByTrainIdAndTravelDate(Long trainId, LocalDate travelDate);

    boolean existsByTrainIdAndTravelDateAndCoachClassAndQuotaType(
            Long trainId, LocalDate travelDate, CoachClass coachClass, QuotaType quotaType);
}
