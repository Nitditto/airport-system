package com.nitditto.service.impl;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.FlightRepository;
import com.nitditto.repository.FlightScheduleRepository;
import com.nitditto.service.FlightScheduleGenerationService;
import com.nitditto.service.FlightScheduleRenewalService;
import feign.FeignException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Điều phối có gọi HTTP (airline-core) nên không bọc transaction; mỗi lịch được sinh trong transaction ngắn riêng của
 * {@link FlightScheduleGenerationService}, một lịch lỗi không làm hỏng các lịch còn lại.
 */
@Slf4j
@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class FlightScheduleRenewalServiceImpl implements FlightScheduleRenewalService {

  // ≤ 200 để khớp giới hạn batch-by-ids của airline-core.
  static final int BATCH_SIZE = 100;

  private final FlightScheduleRepository flightScheduleRepository;
  private final FlightRepository flightRepository;
  private final AirlineClient airlineClient;
  private final FlightScheduleGenerationService generationService;
  private final Clock clock;
  private final int maxPerAirline;

  public FlightScheduleRenewalServiceImpl(final FlightScheduleRepository flightScheduleRepository,
      final FlightRepository flightRepository, final AirlineClient airlineClient,
      final FlightScheduleGenerationService generationService, final Clock clock,
      @Value("${flight.schedule-renewal.max-instances-per-airline:1000}") final int maxPerAirline) {
    this.flightScheduleRepository = flightScheduleRepository;
    this.flightRepository = flightRepository;
    this.airlineClient = airlineClient;
    this.generationService = generationService;
    this.clock = clock;
    this.maxPerAirline = maxPerAirline;
  }

  @Override
  public int renewAll() {
    final LocalDate today = LocalDate.now(this.clock);
    // Ngân sách còn lại của từng hãng trong một lần chạy đêm; hết thì phần còn lại để đêm sau bù tiếp.
    final Map<UUID, Integer> remaining = new HashMap<>();
    int generated = 0;
    Pageable pageable = PageRequest.of(0, BATCH_SIZE, Sort.by("id"));
    Page<FlightSchedule> page;
    do {
      page = this.flightScheduleRepository
          .findByAutoRenewTrueAndIsActiveTrueAndEndDateGreaterThanEqual(today, pageable);
      generated += this.renewBatch(page.getContent(), remaining);
      pageable = page.nextPageable();
    } while (page.hasNext());
    return generated;
  }

  private int renewBatch(final List<FlightSchedule> schedules, final Map<UUID, Integer> remaining) {
    if (schedules.isEmpty()) {
      return 0;
    }
    final Map<UUID, Flight> flightById = this.flightRepository
        .findAllById(schedules.stream().map(FlightSchedule::getFlightId).distinct().toList())
        .stream().collect(Collectors.toMap(Flight::getId, Function.identity()));
    final Map<UUID, AirlineResponse> airlineById = this.loadAirlines(flightById);
    if (airlineById == null) {
      return 0;
    }

    int generated = 0;
    for (final FlightSchedule schedule : schedules) {
      final Flight flight = flightById.get(schedule.getFlightId());
      if (flight == null || !this.isActive(airlineById.get(flight.getAirlineId()))) {
        continue;
      }
      final int budget = remaining.getOrDefault(flight.getAirlineId(), this.maxPerAirline);
      if (budget <= 0) {
        log.warn("Airline renewal budget exhausted, deferring scheduleId={} airlineId={}", schedule.getId(),
            flight.getAirlineId());
        continue;
      }
      final int created = this.renewOne(schedule, flight, budget);
      remaining.put(flight.getAirlineId(), budget - created);
      generated += created;
    }
    return generated;
  }

  private int renewOne(final FlightSchedule schedule, final Flight flight, final int budget) {
    try {
      return this.generationService.generateAhead(schedule, flight, budget).generated();
    } catch (final BusinessException ex) {
      // Máy bay đang bảo dưỡng: bỏ qua đêm nay, máy bay hoạt động lại thì lần chạy sau sinh bù.
      log.warn("Skipped flight schedule renewal scheduleId={}: {}", schedule.getId(), ex.getMessage());
      return 0;
    } catch (final RuntimeException ex) {
      // Lịch lỗi (vd. máy bay không còn) sẽ được thử lại ở lần chạy sau; không chặn các lịch khác.
      log.error("Could not renew flight schedule scheduleId={}: {}", schedule.getId(), ex.getMessage(), ex);
      return 0;
    }
  }

  /** null nếu airline-core không với tới: bỏ cả lô, lần chạy đêm sau sẽ thử lại. */
  private Map<UUID, AirlineResponse> loadAirlines(final Map<UUID, Flight> flightById) {
    final List<UUID> airlineIds = flightById.values().stream().map(Flight::getAirlineId).distinct().toList();
    try {
      return this.airlineClient.getAirlinesByIds(airlineIds).getData();
    } catch (final FeignException ex) {
      log.warn("Skipping schedule renewal batch, airline-core unavailable: status={}", ex.status());
      return null;
    }
  }

  // Chỉ hãng ACTIVE: hãng chờ duyệt chưa công khai, hãng tạm dừng/bị cấm chỉ còn đọc.
  private boolean isActive(final AirlineResponse airline) {
    return airline != null && airline.getStatus() == AirlineStatus.ACTIVE;
  }
}
