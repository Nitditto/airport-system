package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.enums.PaymentGateway;
import com.nitditto.model.SeatChangeOrder;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.payload.response.SeatChangeResponse;
import com.nitditto.payload.response.SeatHoldResponse;
import com.nitditto.repository.SeatChangeOrderRepository;
import com.nitditto.client.PricingClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.model.Booking;
import com.nitditto.model.Ticket;
import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.request.SeatHoldRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FareResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.SeatReservationService;
import com.nitditto.service.impl.SeatChangeServiceImpl;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionOperations;

@ExtendWith(MockitoExtension.class)
class SeatChangeServiceImplTest {

  // 15:00 giờ Việt Nam.
  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private TicketRepository ticketRepository;
  @Mock
  private BookingService bookingService;
  @Mock
  private SeatReservationService seatReservationService;
  @Mock
  private SeatClient seatClient;
  @Mock
  private PricingClient pricingClient;
  @Mock
  private FlightClient flightClient;
  @Mock
  private SeatChangeOrderRepository orderRepository;
  @Mock
  private PaymentClient paymentClient;

  private SeatChangeServiceImpl service;
  private Booking booking;
  private final UUID userId = UUID.randomUUID();
  private final UUID oldSeat = UUID.randomUUID();
  private final UUID otherSeat = UUID.randomUUID();
  private final UUID newSeat = UUID.randomUUID();
  private final UUID cabinClassId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    this.service = new SeatChangeServiceImpl(this.bookingRepository, this.orderRepository, this.paymentClient,
        this.ticketRepository, this.bookingService,
        this.seatReservationService, this.seatClient, this.pricingClient, this.flightClient,
        TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));
    this.booking = new Booking();
    this.booking.setId(UUID.randomUUID());
    this.booking.setUserId(this.userId);
    this.booking.setFareId(UUID.randomUUID());
    this.booking.setFlightInstanceId(UUID.randomUUID());
    this.booking.setBookingStatus(BookingStatus.CONFIRMED);
    this.booking.setSeatInstanceIds(List.of(this.otherSeat, this.oldSeat));
    when(this.bookingRepository.findById(this.booking.getId())).thenReturn(Optional.of(this.booking));
  }

  private final Ticket otherTicket = Ticket.builder().ticketStatus(TicketStatus.BOOKED).build();
  private final Ticket oldTicket = Ticket.builder().ticketStatus(TicketStatus.BOOKED).build();

  private void ticketsAre(final TicketStatus status) {
    this.otherTicket.setSeatInstanceId(this.otherSeat);
    this.oldTicket.setSeatInstanceId(this.oldSeat);
    this.oldTicket.setTicketStatus(status);
    when(this.ticketRepository.findByBookingId(this.booking.getId()))
        .thenReturn(List.of(this.otherTicket, this.oldTicket));
  }

  private void departsAt(final LocalDateTime vietnamTime) {
    when(this.flightClient.getFlightInstance(this.booking.getFlightInstanceId())).thenReturn(ResponseEntity.ok(
        ApiResponse.success(FlightInstanceResponse.builder().departureDateTime(vietnamTime).build())));
  }

  private void surcharges(final double current, final double next) {
    when(this.seatClient.calculateSeatPrice(List.of(this.oldSeat))).thenReturn(current);
    when(this.seatClient.calculateSeatPrice(List.of(this.newSeat))).thenReturn(next);
  }

  private SeatChangeRequest request() {
    return new SeatChangeRequest(this.oldSeat, this.newSeat, null);
  }

  @Test
  void changesToASeatNoDearer_holdsAndBooksTheNewSeat_thenFreesTheOldOne() {
    ticketsAre(TicketStatus.BOOKED);
    departsAt(LocalDateTime.of(2026, 12, 27, 9, 0));
    surcharges(100_000, 0);
    when(this.pricingClient.getFareById(this.booking.getFareId()))
        .thenReturn(ApiResponse.success(FareResponse.builder().cabinClassId(this.cabinClassId).build()));
    when(this.seatClient.hold(any(), any())).thenReturn(ApiResponse.success(new SeatHoldResponse()));

    this.service.changeSeat(this.booking.getId(), this.userId, request());

    final ArgumentCaptor<SeatHoldRequest> hold = ArgumentCaptor.forClass(SeatHoldRequest.class);
    verify(this.seatClient).hold(any(), hold.capture());
    assertThat(hold.getValue().getCabinClassId()).isEqualTo(this.cabinClassId);
    assertThat(hold.getValue().getFlightInstanceId()).isEqualTo(this.booking.getFlightInstanceId());
    verify(this.seatReservationService).confirmBooked(this.userId, List.of(this.newSeat));
    assertThat(this.booking.getSeatInstanceIds()).containsExactly(this.otherSeat, this.newSeat);
    // Chỉ vé của hành khách đang ngồi ghế cũ đổi theo.
    assertThat(this.oldTicket.getSeatInstanceId()).isEqualTo(this.newSeat);
    assertThat(this.otherTicket.getSeatInstanceId()).isEqualTo(this.otherSeat);
    verify(this.ticketRepository).saveAll(List.of(this.oldTicket));
    verify(this.seatReservationService).freeQuietly(List.of(this.oldSeat));
  }

  @Test
  void dearerSeat_withoutAGateway_isRejectedBeforeHolding() {
    ticketsAre(TicketStatus.BOOKED);
    departsAt(LocalDateTime.of(2026, 12, 27, 9, 0));
    surcharges(0, 150_000);

    assertThatThrownBy(() -> this.service.changeSeat(this.booking.getId(), this.userId, request()))
        .isInstanceOf(BusinessException.class).hasMessageContaining("payment gateway");
    verify(this.seatClient, never()).hold(any(), any());
  }

  @Test
  void dearerSeat_holdsTheSeat_andChargesOnlyTheDifference_withoutChangingTheBookingYet() {
    ticketsAre(TicketStatus.BOOKED);
    departsAt(LocalDateTime.of(2026, 12, 27, 9, 0));
    surcharges(60_000, 300_000);
    when(this.pricingClient.getFareById(this.booking.getFareId()))
        .thenReturn(ApiResponse.success(FareResponse.builder().cabinClassId(this.cabinClassId).build()));
    final Instant holdUntil = NOW.plusSeconds(900);
    when(this.seatClient.hold(any(), any())).thenReturn(ApiResponse.success(
        SeatHoldResponse.builder().seatInstanceIds(List.of(this.newSeat)).expiresAt(holdUntil).build()));
    when(this.orderRepository.save(any(SeatChangeOrder.class))).thenAnswer(inv -> {
      final SeatChangeOrder order = inv.getArgument(0);
      order.setId(UUID.randomUUID());
      return order;
    });
    final PaymentInitiateResponse initiated = new PaymentInitiateResponse();
    initiated.setCheckoutUrl("https://pay.example/checkout");
    when(this.paymentClient.initiatePayment(any())).thenReturn(ResponseEntity.ok(ApiResponse.success(initiated)));

    final SeatChangeResponse response = this.service.changeSeat(this.booking.getId(), this.userId,
        new SeatChangeRequest(this.oldSeat, this.newSeat, PaymentGateway.VNPAY));

    assertThat(response.amount()).isEqualTo(240_000);
    assertThat(response.checkoutUrl()).isEqualTo("https://pay.example/checkout");
    final ArgumentCaptor<PaymentInitiateRequest> payment = ArgumentCaptor.forClass(PaymentInitiateRequest.class);
    verify(this.paymentClient).initiatePayment(payment.capture());
    assertThat(payment.getValue().getBookingId()).isEqualTo(response.orderId());
    assertThat(payment.getValue().getExpiresAt()).isEqualTo(holdUntil);
    verify(this.seatReservationService, never()).confirmBooked(any(), any());
    assertThat(this.booking.getSeatInstanceIds()).containsExactly(this.otherSeat, this.oldSeat);
  }

  @Test
  void afterCheckIn_seatsCannotChange() {
    ticketsAre(TicketStatus.CHECKED_IN);

    assertThatThrownBy(() -> this.service.changeSeat(this.booking.getId(), this.userId, request()))
        .isInstanceOf(BusinessException.class).hasMessageContaining("check-in");
  }

  @Test
  void lessThanAnHourBeforeDeparture_seatsCannotChange() {
    ticketsAre(TicketStatus.BOOKED);
    departsAt(LocalDateTime.of(2026, 12, 26, 15, 30));

    assertThatThrownBy(() -> this.service.changeSeat(this.booking.getId(), this.userId, request()))
        .isInstanceOf(BusinessException.class).hasMessageContaining("1 hour");
  }

  @Test
  void seatOutsideTheBooking_orAnotherUser_isRejected() {
    assertThatThrownBy(() -> this.service.changeSeat(this.booking.getId(), UUID.randomUUID(), request()))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> this.service.changeSeat(this.booking.getId(), this.userId,
        new SeatChangeRequest(UUID.randomUUID(), this.newSeat, null))).isInstanceOf(BusinessException.class);
  }
}
