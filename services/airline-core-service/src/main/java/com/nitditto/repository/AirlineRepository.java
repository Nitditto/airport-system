package com.nitditto.repository;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.model.Airline;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface AirlineRepository extends JpaRepository<Airline, UUID>, JpaSpecificationExecutor<Airline> {

  Optional<Airline> findByOwnerId(UUID ownerId);

  boolean existsByOwnerId(UUID ownerId);

  boolean existsByIataCode(String iataCode);

  boolean existsByIcaoCode(String icaoCode);

  List<Airline> findByStatus(AirlineStatus status);
}
