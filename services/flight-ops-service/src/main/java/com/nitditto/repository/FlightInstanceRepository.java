package com.nitditto.repository;

import com.nitditto.model.FlightInstance;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FlightInstanceRepository extends JpaRepository<FlightInstance, UUID>,
        JpaSpecificationExecutor<FlightInstance> {

    @Query("""
                select fi from FlightInstance fi
                where fi.airlineId = :airlineId
                and (:departureAirportId is null or fi.departureAirportId = :departureAirportId)
                and (:arrivalAirportId is null or fi.arrivalAirportId = :arrivalAirportId)
                and (:flightId is null or fi.flightId = :flightId)
                and (:dayStart is null or fi.departureDateTime >= :dayStart)
                and (:dayEnd is null or fi.arrivalDateTime <= :dayEnd)
            """)
    Page<FlightInstance> findByAirlineId(@Param("airlineId") UUID airlineId,
            @Param("departureAirportId") UUID departureAirportId,
            @Param("arrivalAirportId") UUID arrivalAirportId,
            @Param("flightId") UUID flightId,
            @Param("dayStart") LocalDateTime dayStart,
            @Param("dayEnd") LocalDateTime dayEnd,
            Pageable pageable);

    // Tìm cho khách: chỉ chuyến còn mở bán, đủ chỗ cho số khách, chưa cất cánh,
    // khởi hành trong khoảng [dayStart, dayEnd).
    @Query("""
                select fi from FlightInstance fi
                where fi.departureAirportId = :departureAirportId
                and fi.arrivalAirportId = :arrivalAirportId
                and fi.departureDateTime >= :dayStart
                and fi.departureDateTime < :dayEnd
                and fi.departureDateTime > :now
                and fi.status = com.nitditto.enums.FlightStatus.SCHEDULED
                and fi.isActive = true
                and fi.availableSeats >= :passengers
                and fi.airlineId not in :lockedAirlineIds
            """)
    Page<FlightInstance> searchOpenForSale(@Param("departureAirportId") UUID departureAirportId,
            @Param("arrivalAirportId") UUID arrivalAirportId,
            @Param("dayStart") LocalDateTime dayStart,
            @Param("dayEnd") LocalDateTime dayEnd,
            @Param("now") LocalDateTime now,
            @Param("passengers") int passengers,
            @Param("lockedAirlineIds") Collection<UUID> lockedAirlineIds,
            Pageable pageable);

    /**
     * Đặt availableSeats = totalSeats - bookedSeats ngay trong UPDATE (kẹp về 0), không đọc-sửa-ghi ở Java: không ghi đè
     * khi owner đang sửa cùng chuyến, và nhận trùng event vẫn ra cùng kết quả.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            update FlightInstance fi
               set fi.availableSeats = case when fi.totalSeats - :bookedSeats < 0 then 0
                                            else fi.totalSeats - :bookedSeats end
             where fi.id = :id""")
    int syncAvailableSeats(@Param("id") UUID id, @Param("bookedSeats") int bookedSeats);

    // Chỉ cần giờ khởi hành để biết suất nào của lịch đã có: không load cả entity.
    @Query("""
            select fi.departureDateTime from FlightInstance fi
             where fi.scheduleId = :scheduleId
               and fi.departureDateTime >= :from
               and fi.departureDateTime < :to""")
    List<LocalDateTime> findDepartureDateTimes(@Param("scheduleId") UUID scheduleId,
            @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // Suất sắp khởi hành, còn mở và chưa có ghế nào bán: đổi giờ cho các suất này không ảnh hưởng khách nào.
    @Query("""
            select fi from FlightInstance fi
             where fi.scheduleId = :scheduleId
               and fi.departureDateTime > :now
               and fi.status = com.nitditto.enums.FlightStatus.SCHEDULED
               and fi.availableSeats = fi.totalSeats""")
    List<FlightInstance> findUnsoldUpcomingBySchedule(@Param("scheduleId") UUID scheduleId,
            @Param("now") LocalDateTime now);

    boolean existsByFlightId(UUID flightId);

    Optional<FlightInstance> findByAirlineIdAndId(UUID airlineId, UUID id);

  interface AirlineSeats {
    UUID getAirlineId();

    long getFlights();

    long getSeats();

    long getSold();
  }

  // Chuyến huỷ không có ghế để bán nên không tính vào tỉ lệ lấp đầy.
  @Query("SELECT f.airlineId AS airlineId, COUNT(f) AS flights, SUM(f.totalSeats) AS seats, "
      + "SUM(f.totalSeats - f.availableSeats) AS sold FROM FlightInstance f "
      + "WHERE f.departureDateTime >= :from AND f.departureDateTime < :to "
      + "AND f.status <> com.nitditto.enums.FlightStatus.CANCELLED AND f.totalSeats > 0 GROUP BY f.airlineId")
  List<AirlineSeats> sumSeatsByAirline(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

  @Query("SELECT f.airlineId AS airlineId, COUNT(f) AS flights, SUM(f.totalSeats) AS seats, "
      + "SUM(f.totalSeats - f.availableSeats) AS sold FROM FlightInstance f WHERE f.airlineId = :airlineId "
      + "AND f.departureDateTime >= :from AND f.departureDateTime < :to "
      + "AND f.status <> com.nitditto.enums.FlightStatus.CANCELLED AND f.totalSeats > 0 GROUP BY f.airlineId")
  AirlineSeats sumSeatsOfAirline(@Param("airlineId") UUID airlineId, @Param("from") LocalDateTime from,
      @Param("to") LocalDateTime to);
}
