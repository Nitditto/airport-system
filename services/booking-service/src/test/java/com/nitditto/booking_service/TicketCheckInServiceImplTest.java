package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.model.Booking;
import com.nitditto.model.Ticket;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.impl.TicketCheckInServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class TicketCheckInServiceImplTest {

  // 15:00 giờ Việt Nam.
  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private TicketRepository ticketRepository;
  @Mock
  private BookingService bookingService;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private FlightClient flightClient;

  private TicketCheckInServiceImpl service;
  private Booking booking;
  private Ticket ticket;
  private final UUID userId = UUID.randomUUID();
  private final UUID ownerId = UUID.randomUUID();
  private final UUID airlineId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    this.service = new TicketCheckInServiceImpl(this.bookingRepository, this.ticketRepository, this.bookingService,
        this.airlineClient, this.flightClient, Clock.fixed(NOW, ZoneOffset.UTC));
    this.booking = new Booking();
    this.booking.setId(UUID.randomUUID());
    this.booking.setUserId(this.userId);
    this.booking.setAirlineId(this.airlineId);
    this.booking.setFlightInstanceId(UUID.randomUUID());
    this.booking.setBookingStatus(BookingStatus.CONFIRMED);
    this.ticket = Ticket.builder().ticketStatus(TicketStatus.BOOKED).bookingId(this.booking.getId()).build();
    this.ticket.setId(UUID.randomUUID());
  }

  private void departsAt(final LocalDateTime vietnamTime) {
    final FlightInstanceResponse flight = FlightInstanceResponse.builder().departureDateTime(vietnamTime).build();
    when(this.flightClient.getFlightInstance(this.booking.getFlightInstanceId()))
        .thenReturn(ResponseEntity.ok(ApiResponse.success(flight)));
  }

  private void ownerOwnsAirline() {
    when(this.ticketRepository.findById(this.ticket.getId())).thenReturn(Optional.of(this.ticket));
    when(this.bookingRepository.findById(this.booking.getId())).thenReturn(Optional.of(this.booking));
    final AirlineResponse airline = new AirlineResponse();
    airline.setId(this.airlineId);
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(ApiResponse.success(airline));
  }

  @Test
  void online_checksInBookedTicketsInsideWindow() {
    when(this.bookingRepository.findById(this.booking.getId())).thenReturn(Optional.of(this.booking));
    departsAt(LocalDateTime.of(2026, 12, 27, 9, 0));
    final Ticket cancelled = Ticket.builder().ticketStatus(TicketStatus.CANCELLED).build();
    when(this.ticketRepository.findByBookingId(this.booking.getId())).thenReturn(List.of(this.ticket, cancelled));

    this.service.checkInOnline(this.booking.getId(), this.userId);

    assertThat(this.ticket.getTicketStatus()).isEqualTo(TicketStatus.CHECKED_IN);
    assertThat(cancelled.getTicketStatus()).isEqualTo(TicketStatus.CANCELLED);
    verify(this.ticketRepository).saveAll(List.of(this.ticket));
  }

  @Test
  void online_rejectsTooEarlyAndTooLate() {
    when(this.bookingRepository.findById(this.booking.getId())).thenReturn(Optional.of(this.booking));
    departsAt(LocalDateTime.of(2026, 12, 27, 16, 0));
    assertThatThrownBy(() -> this.service.checkInOnline(this.booking.getId(), this.userId))
        .isInstanceOf(BusinessException.class);

    departsAt(LocalDateTime.of(2026, 12, 26, 15, 30));
    assertThatThrownBy(() -> this.service.checkInOnline(this.booking.getId(), this.userId))
        .isInstanceOf(BusinessException.class);
    verify(this.ticketRepository, never()).saveAll(anyList());
  }

  @Test
  void online_rejectsOtherUser() {
    when(this.bookingRepository.findById(this.booking.getId())).thenReturn(Optional.of(this.booking));
    assertThatThrownBy(() -> this.service.checkInOnline(this.booking.getId(), UUID.randomUUID()))
        .isInstanceOf(ForbiddenException.class);
  }

  @Test
  void counter_checksInUntilDepartureThenBoards() {
    ownerOwnsAirline();
    departsAt(LocalDateTime.of(2026, 12, 26, 15, 30));
    when(this.ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));

    assertThat(this.service.checkInAtCounter(this.ticket.getId(), this.ownerId).getStatus())
        .isEqualTo(TicketStatus.CHECKED_IN);
    assertThat(this.service.board(this.ticket.getId(), this.ownerId).getStatus()).isEqualTo(TicketStatus.BOARDED);
  }

  @Test
  void board_requiresCheckIn() {
    ownerOwnsAirline();
    assertThatThrownBy(() -> this.service.board(this.ticket.getId(), this.ownerId))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void counter_rejectsOwnerOfAnotherAirline() {
    ownerOwnsAirline();
    this.booking.setAirlineId(UUID.randomUUID());
    assertThatThrownBy(() -> this.service.checkInAtCounter(this.ticket.getId(), this.ownerId))
        .isInstanceOf(ForbiddenException.class);
  }
}
