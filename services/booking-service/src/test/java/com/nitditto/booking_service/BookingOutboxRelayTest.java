package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.embeddable.ContactInfo;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.CabinClassType;
import com.nitditto.enums.RefundStatus;
import com.nitditto.event.BookingOutboxRelay;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.model.Passenger;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.payload.event.BookingReservationEvent.TicketLine;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.PassengerRepository;
import com.nitditto.service.TicketDetailsService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

class BookingOutboxRelayTest {

  private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

  private final BookingOutboxRepository outboxRepository = mock(BookingOutboxRepository.class);
  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final PassengerRepository passengerRepository = mock(PassengerRepository.class);
  private final FlightClient flightClient = mock(FlightClient.class);
  private final PaymentClient paymentClient = mock(PaymentClient.class);
  private final TicketDetailsService ticketDetailsService = mock(TicketDetailsService.class);
  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
  private final BookingOutboxRelay relay = new BookingOutboxRelay(this.outboxRepository, this.bookingRepository,
      this.passengerRepository, this.flightClient, this.paymentClient, this.ticketDetailsService, this.kafkaTemplate,
      Clock.fixed(NOW, ZoneOffset.UTC), "booking.reservation.confirmed", "booking.reservation.cancelled",
      "booking.reservation.expired", "booking.reservation.rescheduled",
      "booking.reservation.payment-failed", "booking.reservation.refunded", 50, 7);

  private final UUID bookingId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    when(this.bookingRepository.findAllById(any())).thenReturn(List.of(this.booking(this.bookingId, "khach@example.com")));
    final Passenger passenger = Passenger.builder().bookingId(this.bookingId).firstName("An").lastName("Nguyen").build();
    when(this.passengerRepository.findByBookingIdIn(any())).thenReturn(List.of(passenger));
    final PaymentDTO payment = PaymentDTO.builder().amount(1_500_000d).build();
    when(this.paymentClient.getPaymentsByBookingIds(any()))
        .thenReturn(ApiResponse.success(Map.of(this.bookingId, payment)));
    when(this.kafkaTemplate.send(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));
  }

  @Test
  void pendingRow_isPublished_withItsOwnEventId_andMarkedPublished() {
    final BookingOutboxEvent row = this.pending(BookingStatus.CONFIRMED);
    this.givenPending(row);

    assertThat(this.relay.publishPending()).isEqualTo(1);

    final ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.confirmed"), eq(this.bookingId.toString()),
        payload.capture());
    final BookingReservationEvent event = (BookingReservationEvent) payload.getValue();
    // eventId cố định từ lúc ghi outbox: gửi lại bao nhiêu lần consumer vẫn khử trùng được.
    assertThat(event.eventId()).isEqualTo(row.getEventId());
    assertThat(event.contactEmail()).isEqualTo("khach@example.com");
    assertThat(event.totalAmount()).isEqualTo(1_500_000d);
    assertThat(event.passengerNames()).containsExactly("Nguyen An");
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.PUBLISHED);
    assertThat(row.getPublishedAt()).isEqualTo(NOW);
    assertThat(row.getAttempts()).isEqualTo(1);
  }

  @Test
  void cancelledRow_carriesRefundOutcome() {
    final BookingOutboxEvent row = this.pending(BookingStatus.CANCELLED);
    row.setRefundAmount(1_200_000d);
    row.setRefundStatus(RefundStatus.PENDING);
    this.givenPending(row);

    this.relay.publishPending();

    final ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.cancelled"), anyString(), payload.capture());
    final BookingReservationEvent event = (BookingReservationEvent) payload.getValue();
    assertThat(event.refundAmount()).isEqualTo(1_200_000d);
    assertThat(event.refundStatus()).isEqualTo(RefundStatus.PENDING);
  }

  @Test
  void confirmedRow_carriesTicketDetails_cancelledRowDoesNot() {
    final TicketDetails details = new TicketDetails(null, "2h 05m", "SkyLine", "Phổ thông tiêu chuẩn",
        CabinClassType.ECONOMY, List.of(new TicketLine("Nguyen An", "7380000000011", "14A")), List.of("14A"), 1, 23d, 7d,
        List.of(), 0d, 0d);
    when(this.ticketDetailsService.load(any(), any(), any())).thenReturn(Map.of(this.bookingId, details));
    this.givenPending(this.pending(BookingStatus.CONFIRMED), this.pending(BookingStatus.CANCELLED));

    this.relay.publishPending();

    final ArgumentCaptor<Object> confirmed = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.confirmed"), anyString(), confirmed.capture());
    assertThat(((BookingReservationEvent) confirmed.getValue()).details()).isEqualTo(details);
    final ArgumentCaptor<Object> cancelled = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.cancelled"), anyString(), cancelled.capture());
    assertThat(((BookingReservationEvent) cancelled.getValue()).details()).isNull();
  }

  @Test
  void rescheduledRow_goesToTheRescheduledTopic() {
    final BookingOutboxEvent row = this.pending(BookingStatus.CONFIRMED);
    row.setKind(BookingOutboxEvent.Kind.FLIGHT_RESCHEDULED);
    this.givenPending(row);

    this.relay.publishPending();

    verify(this.kafkaTemplate).send(eq("booking.reservation.rescheduled"), eq(this.bookingId.toString()), any());
  }

  @Test
  void paymentFailedAndRefundRows_goToTheirOwnTopics() {
    final BookingOutboxEvent failed = this.pending(BookingStatus.PENDING);
    failed.setKind(BookingOutboxEvent.Kind.PAYMENT_FAILED);
    final BookingOutboxEvent refunded = this.pending(BookingStatus.CANCELLED);
    refunded.setKind(BookingOutboxEvent.Kind.REFUND_SUCCEEDED);
    this.givenPending(failed, refunded);

    this.relay.publishPending();

    verify(this.kafkaTemplate).send(eq("booking.reservation.payment-failed"), eq(this.bookingId.toString()), any());
    verify(this.kafkaTemplate).send(eq("booking.reservation.refunded"), eq(this.bookingId.toString()), any());
  }

  @Test
  void kafkaDown_keepsRowPending_andStopsSoLaterEventsDoNotOvertake() {
    final BookingOutboxEvent confirmed = this.pending(BookingStatus.CONFIRMED);
    final BookingOutboxEvent cancelled = this.pending(BookingStatus.CANCELLED);
    this.givenPending(confirmed, cancelled);
    when(this.kafkaTemplate.send(anyString(), anyString(), any()))
        .thenReturn(CompletableFuture.failedFuture(new TimeoutException("Topic not present in metadata")));

    assertThat(this.relay.publishPending()).isZero();

    verify(this.kafkaTemplate, times(1)).send(anyString(), anyString(), any());
    assertThat(confirmed.getStatus()).isEqualTo(BookingOutboxEvent.Status.PENDING);
    assertThat(confirmed.getAttempts()).isEqualTo(1);
    assertThat(confirmed.getLastError()).contains("not present in metadata");
    assertThat(cancelled.getAttempts()).isZero();
  }

  @Test
  void permanentFailure_marksRowFailed_andDoesNotBlockTheRowsBehindIt() {
    final BookingOutboxEvent broken = this.pending(BookingStatus.CONFIRMED);
    final BookingOutboxEvent noTopic = this.pending(BookingStatus.PENDING);
    final BookingOutboxEvent healthy = this.pending(BookingStatus.CANCELLED);
    this.givenPending(broken, noTopic, healthy);
    when(this.kafkaTemplate.send(eq("booking.reservation.confirmed"), anyString(), any()))
        .thenThrow(new SerializationException("cannot serialize"));

    assertThat(this.relay.publishPending()).isEqualTo(1);

    assertThat(broken.getStatus()).isEqualTo(BookingOutboxEvent.Status.FAILED);
    assertThat(broken.getLastError()).contains("cannot serialize");
    assertThat(noTopic.getStatus()).isEqualTo(BookingOutboxEvent.Status.FAILED);
    assertThat(noTopic.getLastError()).contains("No topic");
    assertThat(healthy.getStatus()).isEqualTo(BookingOutboxEvent.Status.PUBLISHED);
  }

  @Test
  void blankContactEmail_isSkipped() {
    when(this.bookingRepository.findAllById(any())).thenReturn(List.of(this.booking(this.bookingId, "  ")));
    final BookingOutboxEvent row = this.pending(BookingStatus.CONFIRMED);
    this.givenPending(row);

    this.relay.publishPending();

    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.SKIPPED);
  }

  @Test
  void bookingWithoutContactEmail_isSkipped_notPublished() {
    when(this.bookingRepository.findAllById(any())).thenReturn(List.of(this.booking(this.bookingId, null)));
    final BookingOutboxEvent row = this.pending(BookingStatus.CONFIRMED);
    this.givenPending(row);

    this.relay.publishPending();

    verify(this.kafkaTemplate, never()).send(anyString(), anyString(), any());
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.SKIPPED);
  }

  @Test
  void enrichmentIsBatched_andFlightServiceDownStillPublishes() {
    when(this.flightClient.getFlightInstancesByIds(any())).thenThrow(new RuntimeException("down"));
    this.givenPending(this.pending(BookingStatus.CONFIRMED), this.pending(BookingStatus.CANCELLED));

    assertThat(this.relay.publishPending()).isEqualTo(2);

    verify(this.flightClient, times(1)).getFlightInstancesByIds(any());
    verify(this.paymentClient, times(1)).getPaymentsByBookingIds(any());
  }

  private void givenPending(final BookingOutboxEvent... rows) {
    when(this.outboxRepository.findByStatusOrderByCreatedAtAscIdAsc(eq(BookingOutboxEvent.Status.PENDING), any()))
        .thenReturn(List.of(rows));
  }

  private BookingOutboxEvent pending(final BookingStatus status) {
    final BookingOutboxEvent row = BookingOutboxEvent.builder().eventId(UUID.randomUUID()).bookingId(this.bookingId)
        .bookingStatus(status).status(BookingOutboxEvent.Status.PENDING).build();
    row.setCreatedAt(NOW.minusSeconds(5));
    return row;
  }

  private Booking booking(final UUID id, final String email) {
    final Booking booking = Booking.builder().bookingReference("BKABC123").flightInstanceId(UUID.randomUUID())
        .contactInfo(email == null ? null : ContactInfo.builder().email(email).build()).build();
    booking.setId(id);
    return booking;
  }
}
