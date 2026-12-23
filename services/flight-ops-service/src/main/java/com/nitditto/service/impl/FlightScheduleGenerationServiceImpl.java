package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FlightScheduleMapper;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightInstance;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.request.FlightInstanceRequest;
import com.nitditto.payload.response.FlightScheduleGenerationResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.repository.FlightRepository;
import com.nitditto.repository.FlightScheduleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FlightInstanceService;
import com.nitditto.service.FlightScheduleGenerationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
public class FlightScheduleGenerationServiceImpl implements FlightScheduleGenerationService {

  private final FlightScheduleRepository flightScheduleRepository;
  private final FlightRepository flightRepository;
  private final FlightInstanceRepository flightInstanceRepository;
  private final FlightInstanceService flightInstanceService;
  private final AirlineOwnershipGuard ownershipGuard;
  private final Clock clock;
  private final int horizonDays;
  private final int maxPerSchedule;

  public FlightScheduleGenerationServiceImpl(final FlightScheduleRepository flightScheduleRepository,
      final FlightRepository flightRepository, final FlightInstanceRepository flightInstanceRepository,
      final FlightInstanceService flightInstanceService, final AirlineOwnershipGuard ownershipGuard,
      final Clock clock, @Value("${flight.schedule-renewal.horizon-days:60}") final int horizonDays,
      @Value("${flight.schedule-renewal.max-instances-per-schedule:200}") final int maxPerSchedule) {
    this.flightScheduleRepository = flightScheduleRepository;
    this.flightRepository = flightRepository;
    this.flightInstanceRepository = flightInstanceRepository;
    this.flightInstanceService = flightInstanceService;
    this.ownershipGuard = ownershipGuard;
    this.clock = clock;
    this.horizonDays = horizonDays;
    this.maxPerSchedule = maxPerSchedule;
  }

  @Override
  public FlightScheduleGenerationResponse generateAhead(final FlightSchedule schedule, final Flight flight) {
    return this.generateAhead(schedule, flight, this.maxPerSchedule);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public FlightScheduleGenerationResponse generateAhead(final FlightSchedule schedule, final Flight flight,
      final int maxInstances) {
    // Clock là UTC nên "hôm nay" có thể lệch 1 ngày so với giờ Việt Nam; cửa sổ 60 ngày nên không đáng kể.
    final LocalDate today = LocalDate.now(this.clock);
    final LocalDate from = max(schedule.getStartDate(), today);
    final LocalDate until = min(schedule.getEndDate(), today.plusDays(this.horizonDays));
    final LocalDate generatedUntil = schedule.getGeneratedUntil();
    if (from.isAfter(until) || (generatedUntil != null && !generatedUntil.isBefore(until))) {
      return new FlightScheduleGenerationResponse(0, generatedUntil, false);
    }

    final List<FlightInstanceRequest> all = this.missingInstances(schedule, flight, from, until);
    final int limit = Math.min(Math.max(maxInstances, 0), this.maxPerSchedule);
    if (limit == 0 && !all.isEmpty()) {
      return new FlightScheduleGenerationResponse(0, generatedUntil, true);
    }
    // Chạm trần thì chỉ sinh phần đầu (đã theo thứ tự ngày) để không bắn hàng loạt event sinh ghế cùng lúc.
    final boolean hasMore = all.size() > limit;
    final List<FlightInstanceRequest> missing = hasMore ? all.subList(0, limit) : all;
    final LocalDate reached = hasMore ? missing.get(missing.size() - 1).getDepartureDateTime().toLocalDate() : until;
    this.flightInstanceService.createFlightInstances(flight.getAirlineId(), missing);
    // UPDATE đúng một cột: job giữ entity đã đọc từ trước, lưu cả entity sẽ ghi đè lần owner vừa sửa lịch.
    this.flightScheduleRepository.updateGeneratedUntil(schedule.getId(), reached);
    schedule.setGeneratedUntil(reached);
    log.info("Generated {} flight instances scheduleId={} flightId={} until={} hasMore={}", missing.size(),
        schedule.getId(), flight.getId(), reached, hasMore);
    return new FlightScheduleGenerationResponse(missing.size(), reached, hasMore);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public int rescheduleUpcoming(final FlightSchedule schedule) {
    final List<FlightInstance> untouched = this.flightInstanceRepository.findUnsoldUpcomingBySchedule(
        schedule.getId(), LocalDateTime.now(this.clock));
    for (final FlightInstance instance : untouched) {
      final LocalDate day = instance.getDepartureDateTime().toLocalDate();
      instance.setDepartureDateTime(FlightScheduleMapper.departureAt(schedule, day));
      instance.setArrivalDateTime(FlightScheduleMapper.arrivalAt(schedule, day));
    }
    log.info("Rescheduled {} upcoming unsold flight instances scheduleId={}", untouched.size(), schedule.getId());
    return untouched.size();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public FlightScheduleGenerationResponse generateNow(final UUID userId, final UUID scheduleId) {
    final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
    final FlightSchedule schedule = this.flightScheduleRepository.findById(scheduleId)
        .orElseThrow(() -> new ResourceNotFoundException("FlightSchedule", "id", scheduleId));
    // Lịch của hãng khác trả 404 như không tồn tại (cùng quy ước với findOwnedSchedule).
    final Flight flight = this.flightRepository.findByAirlineIdAndId(airlineId, schedule.getFlightId())
        .orElseThrow(() -> new ResourceNotFoundException("FlightSchedule", "id", scheduleId));
    if (!Boolean.TRUE.equals(schedule.getIsActive())) {
      throw new BusinessException("Schedule is inactive");
    }
    return this.generateAhead(schedule, flight);
  }

  private List<FlightInstanceRequest> missingInstances(final FlightSchedule schedule, final Flight flight,
      final LocalDate from, final LocalDate until) {
    // Một query lấy mọi suất đã có trong khoảng rồi so trong bộ nhớ, không hỏi DB từng ngày.
    // So theo NGÀY (mỗi lịch một suất mỗi ngày), không so giờ: đổi giờ bay của lịch không được sinh thêm suất trùng ngày.
    final Set<LocalDate> existingDays = new HashSet<>();
    for (final LocalDateTime departure : this.flightInstanceRepository.findDepartureDateTimes(schedule.getId(),
        from.atStartOfDay(), until.plusDays(1).atStartOfDay())) {
      existingDays.add(departure.toLocalDate());
    }
    return FlightScheduleMapper.toInstanceRequests(schedule, flight, from, until).stream()
        .filter(request -> !existingDays.contains(request.getDepartureDateTime().toLocalDate()))
        .toList();
  }

  private static LocalDate max(final LocalDate a, final LocalDate b) {
    return a.isAfter(b) ? a : b;
  }

  private static LocalDate min(final LocalDate a, final LocalDate b) {
    return a.isBefore(b) ? a : b;
  }
}
