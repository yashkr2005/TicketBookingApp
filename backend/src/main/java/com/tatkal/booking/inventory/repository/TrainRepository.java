package com.tatkal.booking.inventory.repository;

import com.tatkal.booking.inventory.entity.Train;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TrainRepository extends JpaRepository<Train, Long> {

    Optional<Train> findByTrainNumber(String trainNumber);

    List<Train> findBySourceIgnoreCaseAndDestinationIgnoreCase(String source, String destination);
}