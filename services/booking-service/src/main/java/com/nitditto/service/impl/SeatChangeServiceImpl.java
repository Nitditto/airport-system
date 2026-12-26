package com.nitditto.service.impl;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PricingClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FlightInstanceTimes;
import com.nitditto.model.Booking;
import com.nitditto.model.Ticket;
import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.request.SeatHoldRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.FareResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.SeatChangeService;
import com.nitditto.service.SeatReservationService;
import feign.FeignException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
// Có lời gọi HTTP (seat, pricing, flight-ops) nên không giữ transaction; save booking tự chạy transaction riêng.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class SeatChangeServiceImpl implements SeatChangeService {

  static final Duration CHANGE_CLOSES_BEFORE = Duration.ofHours(1);

  private final BookingRepository bookingRepository;
  private final TicketRepository ticketRepository;
  private final BookingService bookingService;
  private final SeatReservationService seatReservationService;
  private final SeatClient seatClient;
  private final PricingClient pricingClient;
  private final FlightClient flightClient;
  private final Clock clock;

  @Override
  public BookingResponse changeSeat(final UUID bookingId, final UUID userId, final SeatChangeRequest request) {
    final Booking booking = this.bookingRepository.findById(bookingId)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", bookingId));
    if (!userId.equals(booking.getUserId())) {
      throw new ForbiddenException("You can only change seats of your own booking");
    }
    this.requireChangeable(booking, request);
    this.requireNoSurcharge(request);

    final List<UUID> newSeat = List.of(request.toSeatInstanceId());
    this.holdNewSeat(userId, booking, newSeat);
    this.seatReservationService.confirmBooked(userId, newSeat);
    final List<UUID> seats = new ArrayList<>(booking.getSeatInstanceIds());
    seats.set(seats.indexOf(request.fromSeatInstanceId()), request.toSeatInstanceId());
    booking.setSeatInstanceIds(seats);
    try {
      this.bookingRepository.save(booking);
    } catch (final RuntimeException ex) {
      this.seatReservationService.freeQuietly(newSeat);
      throw ex;
    }
    // Ghế cũ trả lại sau khi booking đã trỏ sang ghế mới: lỗi ở đây chỉ để ghế cũ kẹt BOOKED, không bán trùng.
    this.seatReservationService.freeQuietly(List.of(request.fromSeatInstanceId()));
    log.info("Seat changed bookingId={} from={} to={}", bookingId, request.fromSeatInstanceId(),
        request.toSeatInstanceId());
    return this.bookingService.getBookingForVerifiedGuest(bookingId);
  }

  private void requireChangeable(final Booking booking, final SeatChangeRequest request) {
    if (booking.getBookingStatus() != BookingStatus.CONFIRMED) {
      throw new BusinessException("Only confirmed bookings can change seats");
    }
    final List<UUID> seats = booking.getSeatInstanceIds() == null ? List.of() : booking.getSeatInstanceIds();
    if (!seats.contains(request.fromSeatInstanceId())) {
      throw new BusinessException("The current seat does not belong to this booking");
    }
    if (seats.contains(request.toSeatInstanceId())) {
      throw new BusinessException("The new seat is already part of this booking");
    }
    for (final Ticket ticket : this.ticketRepository.findByBookingId(booking.getId())) {
      if (ticket.getTicketStatus() != TicketStatus.BOOKED) {
        throw new BusinessException("Seats cannot be changed after check-in");
      }
    }
    if (!this.clock.instant().isBefore(this.departureOf(booking).minus(CHANGE_CLOSES_BEFORE))) {
      throw new BusinessException("Seats can be changed until 1 hour before departure");
    }
  }

  private void requireNoSurcharge(final SeatChangeRequest request) {
    final double current = this.surchargeOf(request.fromSeatInstanceId());
    final double next = this.surchargeOf(request.toSeatInstanceId());
    if (next > current) {
      throw new BusinessException("The new seat costs more than the current one; paid seat changes are not supported yet");
    }
  }

  private double surchargeOf(final UUID seatInstanceId) {
    final Double price = this.seatClient.calculateSeatPrice(List.of(seatInstanceId));
    return price == null ? 0 : price;
  }

  // Giữ ghế mới trong đúng chuyến và hạng của fare, như lúc đặt (seat-service từ chối ghế khác chuyến/hạng).
  private void holdNewSeat(final UUID userId, final Booking booking, final List<UUID> newSeat) {
    final FareResponse fare = this.pricingClient.getFareById(booking.getFareId()).getData();
    try {
      this.seatClient.hold(userId, SeatHoldRequest.builder().seatInstanceIds(newSeat)
          .flightInstanceId(booking.getFlightInstanceId()).cabinClassId(fare.getCabinClassId()).build());
    } catch (final FeignException.BadRequest ex) {
      throw new BusinessException("The new seat is not available or is not in your cabin");
    }
  }

  private Instant departureOf(final Booking booking) {
    final ResponseEntity<ApiResponse<FlightInstanceResponse>> response =
        this.flightClient.getFlightInstance(booking.getFlightInstanceId());
    final Instant departure = FlightInstanceTimes.departureInstant(
        response.getBody() == null ? null : response.getBody().getData());
    if (departure == null) {
      throw new BusinessException("Flight departure time is unknown");
    }
    return departure;
  }
}
