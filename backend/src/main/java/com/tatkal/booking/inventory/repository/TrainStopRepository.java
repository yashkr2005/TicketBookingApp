package com.tatkal.booking.inventory.repository;

import com.tatkal.booking.inventory.entity.Train;
import com.tatkal.booking.inventory.entity.TrainStop;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TrainStopRepository extends JpaRepository<TrainStop, Long> {
    List<TrainStop> findByTrainOrderByStopSequenceAsc(Train train);
    Optional<TrainStop> findByTrainAndStopSequence(Train train, int stopSequence);
}
