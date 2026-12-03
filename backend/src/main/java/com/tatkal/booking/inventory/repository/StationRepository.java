package com.tatkal.booking.inventory.repository;

import com.tatkal.booking.inventory.entity.Station;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StationRepository extends JpaRepository<Station, Long> {
    Optional<Station> findByCode(String code);
    Optional<Station> findByCityIgnoreCase(String city);
}
