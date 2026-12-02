package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.embeddable.ContactInfo;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.event.BookingEventPublisher;
import com.nitditto.event.BookingStatusChangedEvent;
import com.nitditto.model.Booking;
import com.nitditto.model.Passenger;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.PassengerRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

class BookingEventPublisherTest {

  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final PassengerRepository passengerRepository = mock(PassengerRepository.class);
  private final FlightClient flightClient = mock(FlightClient.class);
  private final PaymentClient paymentClient = mock(PaymentClient.class);
  private BookingEventPublisher publisher;

  private final UUID bookingId = UUID.randomUUID();
  private Booking booking;

  @BeforeEach
  void setUp() {
    this.publisher = new BookingEventPublisher(this.kafkaTemplate, this.bookingRepository, this.passengerRepository,
        this.flightClient, this.paymentClient, "booking.reservation.confirmed", "booking.reservation.cancelled",
        "booking.reservation.expired");
    this.booking = mock(Booking.class);
    when(this.booking.getId()).thenReturn(this.bookingId);
    when(this.booking.getBookingReference()).thenReturn("BKABC123");
    final ContactInfo contact = mock(ContactInfo.class);
    when(contact.getEmail()).thenReturn("khach@example.com");
    when(this.booking.getContactInfo()).thenReturn(contact);
    when(this.bookingRepository.findById(this.bookingId)).thenReturn(Optional.of(this.booking));
    final Passenger passenger = mock(Passenger.class);
    when(passenger.getFirstName()).thenReturn("An");
    when(passenger.getLastName()).thenReturn("Nguyen");
    when(this.passengerRepository.findByBookingIdIn(List.of(this.bookingId))).thenReturn(List.of(passenger));
    final PaymentDTO payment = mock(PaymentDTO.class);
    when(payment.getAmount()).thenReturn(1_500_000d);
    when(this.paymentClient.getPaymentsByBookingIds(List.of(this.bookingId)))
        .thenReturn(ApiResponse.success(Map.of(this.bookingId, payment)));
    when(this.kafkaTemplate.send(anyString(), anyString(), any())).thenReturn(new CompletableFuture<>());
  }

  @Test
  void confirmedBooking_isPublishedToConfirmedTopic_keyedByBookingId_withContactEmail() {
    this.publisher.onStatusChanged(new BookingStatusChangedEvent(this.bookingId, BookingStatus.CONFIRMED));

    final ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.confirmed"), eq(this.bookingId.toString()),
        payload.capture());
    final BookingReservationEvent event = (BookingReservationEvent) payload.getValue();
    assertThat(event.contactEmail()).isEqualTo("khach@example.com");
    assertThat(event.status()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(event.totalAmount()).isEqualTo(1_500_000d);
    assertThat(event.passengerNames()).containsExactly("Nguyen An");
    assertThat(event.eventId()).isNotNull();
  }

  @Test
  void expiredAndCancelled_goToTheirOwnTopics() {
    this.publisher.onStatusChanged(new BookingStatusChangedEvent(this.bookingId, BookingStatus.EXPIRED));
    this.publisher.onStatusChanged(new BookingStatusChangedEvent(this.bookingId, BookingStatus.CANCELLED));

    verify(this.kafkaTemplate).send(eq("booking.reservation.expired"), anyString(), any());
    verify(this.kafkaTemplate).send(eq("booking.reservation.cancelled"), anyString(), any());
  }

  @Test
  void cancelledBooking_carriesRefundOutcome() {
    this.publisher.onStatusChanged(
        new BookingStatusChangedEvent(this.bookingId, BookingStatus.CANCELLED, 1_200_000d, RefundStatus.PENDING));

    final ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(eq("booking.reservation.cancelled"), anyString(), payload.capture());
    final BookingReservationEvent event = (BookingReservationEvent) payload.getValue();
    assertThat(event.refundAmount()).isEqualTo(1_200_000d);
    assertThat(event.refundStatus()).isEqualTo(RefundStatus.PENDING);
  }

  @Test
  void bookingWithoutContactEmail_isNotPublished() {
    when(this.booking.getContactInfo()).thenReturn(null);

    this.publisher.onStatusChanged(new BookingStatusChangedEvent(this.bookingId, BookingStatus.CONFIRMED));

    verify(this.kafkaTemplate, never()).send(anyString(), anyString(), any());
  }

  @Test
  void flightServiceDown_stillPublishes_withoutFlightDetails() {
    when(this.flightClient.getFlightInstancesByIds(any())).thenThrow(new RuntimeException("down"));
    when(this.booking.getFlightInstanceId()).thenReturn(UUID.randomUUID());

    this.publisher.onStatusChanged(new BookingStatusChangedEvent(this.bookingId, BookingStatus.CONFIRMED));

    final ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate).send(anyString(), anyString(), payload.capture());
    assertThat(((BookingReservationEvent) payload.getValue()).flightNumber()).isNull();
  }
}
