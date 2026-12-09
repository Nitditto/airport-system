package com.nitditto.service.impl;

import com.nitditto.enums.SeatAvailabilityStatus;
import com.nitditto.event.SeatInventoryChanged;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.FlightInstanceCabin;
import com.nitditto.model.SeatInstance;
import com.nitditto.payload.response.SeatHoldResponse;
import com.nitditto.repository.FlightInstanceCabinRepository;
import com.nitditto.repository.SeatInstanceRepository;
import com.nitditto.service.SeatHoldPolicy;
import com.nitditto.service.SeatHoldScope;
import com.nitditto.service.SeatHoldService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Giữ chỗ ghế bằng cột heldBy/heldUntil trên chính hàng SeatInstance thay vì Redis: cùng transaction + khoá hàng
 * với dữ liệu ghế nên không có hai nguồn sự thật, không thêm hạ tầng, và hết hạn được xử lý lúc đọc/ghi.
 */
@Service
@Transactional(readOnly = true)
public class SeatHoldServiceImpl implements SeatHoldService {

  private final SeatInstanceRepository seatInstanceRepository;
  private final FlightInstanceCabinRepository flightInstanceCabinRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final Duration holdTtl;

  public SeatHoldServiceImpl(final SeatInstanceRepository seatInstanceRepository,
      final FlightInstanceCabinRepository flightInstanceCabinRepository, final ApplicationEventPublisher eventPublisher,
      final Clock clock,
      @Value("${seat.hold.ttl-minutes:15}") final long ttlMinutes) {
    this.seatInstanceRepository = seatInstanceRepository;
    this.flightInstanceCabinRepository = flightInstanceCabinRepository;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.holdTtl = Duration.ofMinutes(ttlMinutes);
  }

  @Override
  @Transactional
  public SeatHoldResponse hold(final UUID userId, final List<UUID> seatInstanceIds, final SeatHoldScope scope) {
    final List<UUID> ids = seatInstanceIds.stream().distinct().toList();
    final Instant now = this.clock.instant();
    final List<SeatInstance> seats = this.lockAll(ids);
    this.requireWithinScope(seats, scope);

    final List<UUID> unavailable = seats.stream()
        .filter(seat -> !SeatHoldPolicy.isOpenFor(seat, userId, now)).map(SeatInstance::getId).toList();
    if (!unavailable.isEmpty()) {
      throw new BusinessException("Seat(s) no longer available: " + unavailable);
    }

    // Người dùng đổi ghế: bỏ các ghế họ đang giữ trên cùng chuyến mà không còn nằm trong lựa chọn mới.
    final Set<UUID> flightInstanceIds = seats.stream().map(SeatInstance::getFlightInstanceId)
        .collect(Collectors.toSet());
    final Set<UUID> keep = new HashSet<>(ids);
    final List<SeatInstance> stale = this.seatInstanceRepository
        .findByFlightInstanceIdInAndHeldBy(flightInstanceIds, userId).stream()
        .filter(seat -> !keep.contains(seat.getId())).toList();
    stale.forEach(this::clearHold);

    final Instant expiresAt = now.plus(this.holdTtl);
    seats.forEach(seat -> {
      seat.setHeldBy(userId);
      seat.setHeldUntil(expiresAt);
    });
    this.seatInstanceRepository.saveAll(stale);
    this.seatInstanceRepository.saveAll(seats);
    return SeatHoldResponse.builder().seatInstanceIds(ids).expiresAt(expiresAt).build();
  }

  @Override
  @Transactional
  public void release(final UUID userId, final List<UUID> seatInstanceIds) {
    final List<SeatInstance> mine = this.lockAll(seatInstanceIds.stream().distinct().toList()).stream()
        .filter(seat -> userId.equals(seat.getHeldBy())).toList();
    mine.forEach(this::clearHold);
    this.seatInstanceRepository.saveAll(mine);
  }

  @Override
  @Transactional
  public void confirmBooked(final UUID userId, final List<UUID> seatInstanceIds) {
    final Instant now = this.clock.instant();
    final List<SeatInstance> seats = this.lockAll(seatInstanceIds.stream().distinct().toList());

    final List<UUID> unavailable = seats.stream()
        .filter(seat -> !SeatHoldPolicy.isOpenFor(seat, userId, now)).map(SeatInstance::getId).toList();
    if (!unavailable.isEmpty()) {
      throw new BusinessException("Seat(s) can no longer be confirmed: " + unavailable);
    }

    seats.forEach(seat -> {
      seat.setStatus(SeatAvailabilityStatus.BOOKED);
      seat.setBooked(true);
      seat.setAvailable(false);
      this.clearHold(seat);
    });
    this.seatInstanceRepository.saveAll(seats);
    this.adjustBookedCounters(seats, 1);
  }

  @Override
  @Transactional
  public void free(final List<UUID> seatInstanceIds) {
    final List<SeatInstance> seats = this.lockAll(seatInstanceIds.stream().distinct().toList());
    final List<SeatInstance> wasBooked = seats.stream()
        .filter(seat -> seat.getStatus() == SeatAvailabilityStatus.BOOKED).toList();
    seats.forEach(seat -> {
      seat.setStatus(SeatAvailabilityStatus.AVAILABLE);
      seat.setBooked(false);
      seat.setAvailable(true);
      this.clearHold(seat);
    });
    this.seatInstanceRepository.saveAll(seats);
    this.adjustBookedCounters(wasBooked, -1);
  }

  private List<SeatInstance> lockAll(final Collection<UUID> ids) {
    final List<SeatInstance> seats = this.seatInstanceRepository.lockAllByIdIn(ids);
    if (seats.size() != ids.size()) {
      final Set<UUID> found = seats.stream().map(SeatInstance::getId).collect(Collectors.toSet());
      final UUID missing = ids.stream().filter(id -> !found.contains(id)).findFirst().orElseThrow();
      throw new ResourceNotFoundException("SeatInstance", "id", missing);
    }
    return seats;
  }

  // Kiểm tra ngay trên các hàng ghế vừa khoá: ghế của chuyến khác hoặc hạng khác với fare thì từ chối cả lô.
  private void requireWithinScope(final List<SeatInstance> seats, final SeatHoldScope scope) {
    if (scope.flightInstanceId() != null
        && seats.stream().anyMatch(seat -> !scope.flightInstanceId().equals(seat.getFlightInstanceId()))) {
      throw new BusinessException("Selected seats do not belong to the requested flight instance");
    }
    if (scope.cabinClassId() == null) {
      return;
    }
    final Set<UUID> cabinIds = seats.stream().map(SeatInstance::getFlightInstanceCabinId).collect(Collectors.toSet());
    final List<FlightInstanceCabin> cabins = this.flightInstanceCabinRepository.findAllById(cabinIds);
    if (cabins.size() != cabinIds.size()
        || cabins.stream().anyMatch(cabin -> !scope.cabinClassId().equals(cabin.getCabinClassId()))) {
      throw new BusinessException("Selected seats are not in the cabin class of the chosen fare");
    }
  }

  private void clearHold(final SeatInstance seat) {
    seat.setHeldBy(null);
    seat.setHeldUntil(null);
  }

  // Giữ số ghế đã bán trên FlightInstanceCabin khớp với trạng thái từng ghế (availableSeats = total - booked).
  // UPDATE nguyên tử ở DB (xem repository). Duyệt cabin theo thứ tự id cố định để hai giao dịch đụng cùng
  // nhiều cabin luôn khoá theo cùng thứ tự, không deadlock.
  private void adjustBookedCounters(final List<SeatInstance> seats, final int delta) {
    if (seats.isEmpty()) {
      return;
    }
    final Map<UUID, Long> countByCabin = seats.stream()
        .collect(Collectors.groupingBy(SeatInstance::getFlightInstanceCabinId, TreeMap::new, Collectors.counting()));
    final Instant now = this.clock.instant();
    countByCabin.forEach((cabinId, count) ->
        this.flightInstanceCabinRepository.adjustBookedSeats(cabinId, delta * count.intValue(), now));
    // flight-ops-service giữ availableSeats để tìm chuyến: báo sau commit (SeatInventoryEventProducer).
    this.eventPublisher.publishEvent(new SeatInventoryChanged(
        seats.stream().map(SeatInstance::getFlightInstanceId).collect(Collectors.toSet())));
  }
}
