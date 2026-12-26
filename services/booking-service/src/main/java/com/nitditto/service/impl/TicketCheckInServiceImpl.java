package com.nitditto.service.impl;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FlightInstanceTimes;
import com.nitditto.mapper.TicketMapper;
import com.nitditto.model.Booking;
import com.nitditto.model.Ticket;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.payload.response.TicketResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.TicketCheckInService;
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
// Có lời gọi HTTP (airline-core, flight-ops) nên không giữ transaction; mỗi saveAll tự chạy trong transaction riêng.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class TicketCheckInServiceImpl implements TicketCheckInService {

  static final Duration CHECK_IN_OPENS_BEFORE = Duration.ofHours(24);
  static final Duration ONLINE_CLOSES_BEFORE = Duration.ofHours(1);

  private final BookingRepository bookingRepository;
  private final TicketRepository ticketRepository;
  private final BookingService bookingService;
  private final AirlineClient airlineClient;
  private final FlightClient flightClient;
  private final Clock clock;

  @Override
  public BookingResponse checkInOnline(final UUID bookingId, final UUID userId) {
    final Booking booking = this.findBooking(bookingId);
    if (!userId.equals(booking.getUserId())) {
      throw new ForbiddenException("You can only check in your own booking");
    }
    this.requireConfirmed(booking);
    final Instant departure = this.departureOf(booking);
    this.requireWindow(departure.minus(CHECK_IN_OPENS_BEFORE), departure.minus(ONLINE_CLOSES_BEFORE),
        "Online check-in is open from 24 hours until 1 hour before departure");

    final List<Ticket> toCheckIn = new ArrayList<>();
    for (final Ticket ticket : this.ticketRepository.findByBookingId(bookingId)) {
      if (ticket.getTicketStatus() == TicketStatus.BOOKED) {
        ticket.setTicketStatus(TicketStatus.CHECKED_IN);
        toCheckIn.add(ticket);
      }
    }
    if (!toCheckIn.isEmpty()) {
      this.ticketRepository.saveAll(toCheckIn);
      log.info("Online check-in bookingId={} tickets={}", bookingId, toCheckIn.size());
    }
    return this.bookingService.getBookingForVerifiedGuest(bookingId);
  }

  @Override
  public TicketResponse checkInAtCounter(final UUID ticketId, final UUID ownerUserId) {
    final Ticket ticket = this.findTicket(ticketId);
    if (ticket.getTicketStatus() == TicketStatus.CHECKED_IN) {
      return TicketMapper.toResponse(ticket);
    }
    final Booking booking = this.findOwnedBooking(ticket, ownerUserId);
    this.requireStatus(ticket, TicketStatus.BOOKED);
    final Instant departure = this.departureOf(booking);
    this.requireWindow(departure.minus(CHECK_IN_OPENS_BEFORE), departure,
        "Counter check-in is open from 24 hours before departure until departure");
    return this.transition(ticket, TicketStatus.CHECKED_IN, booking);
  }

  @Override
  public TicketResponse board(final UUID ticketId, final UUID ownerUserId) {
    final Ticket ticket = this.findTicket(ticketId);
    if (ticket.getTicketStatus() == TicketStatus.BOARDED) {
      return TicketMapper.toResponse(ticket);
    }
    final Booking booking = this.findOwnedBooking(ticket, ownerUserId);
    this.requireStatus(ticket, TicketStatus.CHECKED_IN);
    return this.transition(ticket, TicketStatus.BOARDED, booking);
  }

  private TicketResponse transition(final Ticket ticket, final TicketStatus target, final Booking booking) {
    ticket.setTicketStatus(target);
    final Ticket saved = this.ticketRepository.save(ticket);
    log.info("Ticket {} ticketId={} bookingId={}", target, ticket.getId(), booking.getId());
    return TicketMapper.toResponse(saved);
  }

  private Booking findOwnedBooking(final Ticket ticket, final UUID ownerUserId) {
    final Booking booking = this.findBooking(ticket.getBookingId());
    final UUID airlineId = this.airlineIdOwnedBy(ownerUserId);
    if (airlineId == null || !airlineId.equals(booking.getAirlineId())) {
      throw new ForbiddenException("Ticket does not belong to your airline");
    }
    this.requireConfirmed(booking);
    return booking;
  }

  private void requireConfirmed(final Booking booking) {
    if (booking.getBookingStatus() != BookingStatus.CONFIRMED) {
      throw new BusinessException("Only confirmed bookings can be checked in");
    }
  }

  private void requireStatus(final Ticket ticket, final TicketStatus expected) {
    if (ticket.getTicketStatus() != expected) {
      throw new BusinessException("Ticket must be " + expected + " but is " + ticket.getTicketStatus());
    }
  }

  private void requireWindow(final Instant opens, final Instant closes, final String message) {
    final Instant now = this.clock.instant();
    if (now.isBefore(opens) || !now.isBefore(closes)) {
      throw new BusinessException(message);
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

  // null khi user không sở hữu hãng nào (airline-core trả 404); lỗi khác nổi lên thành 5xx.
  private UUID airlineIdOwnedBy(final UUID userId) {
    try {
      final AirlineResponse airline = this.airlineClient.getAirlineByOwner(userId).getData();
      return airline != null ? airline.getId() : null;
    } catch (final FeignException.NotFound ex) {
      return null;
    }
  }

  private Booking findBooking(final UUID id) {
    return this.bookingRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
  }

  private Ticket findTicket(final UUID id) {
    return this.ticketRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Ticket", "id", id));
  }
}
