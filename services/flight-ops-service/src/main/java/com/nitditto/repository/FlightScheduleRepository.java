package com.nitditto.repository;

import com.nitditto.model.FlightSchedule;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FlightScheduleRepository extends JpaRepository<FlightSchedule, UUID> {

  List<FlightSchedule> findByFlightIdIn(List<UUID> flightIds);

  boolean existsByFlightId(UUID flightId);

  @Modifying
  @Query("update FlightSchedule fs set fs.generatedUntil = :until where fs.id = :id")
  int updateGeneratedUntil(@Param("id") UUID id, @Param("until") LocalDate until);

  // Job đêm: lịch bật tự gia hạn còn hiệu lực. Phân trang vì số lịch của mọi hãng không có giới hạn trên.
  Page<FlightSchedule> findByAutoRenewTrueAndIsActiveTrueAndEndDateGreaterThanEqual(LocalDate today,
      Pageable pageable);
}
