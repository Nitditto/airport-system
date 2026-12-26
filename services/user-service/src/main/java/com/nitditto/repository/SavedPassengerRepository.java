package com.nitditto.repository;

import com.nitditto.model.SavedPassenger;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SavedPassengerRepository extends JpaRepository<SavedPassenger, UUID> {

  Page<SavedPassenger> findByUserId(UUID userId, Pageable pageable);

  long countByUserId(UUID userId);

  Optional<SavedPassenger> findFirstByUserIdAndFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(UUID userId,
      String firstName, String lastName, LocalDate dateOfBirth);

  Optional<SavedPassenger> findByIdAndUserId(UUID id, UUID userId);
}
