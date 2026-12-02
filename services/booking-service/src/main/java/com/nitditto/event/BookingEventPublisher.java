package com.nitditto.event;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.Passenger;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.PassengerRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Phát {@link BookingReservationEvent} sau khi trạng thái booking đã commit, để notification-service không gửi email cho
 * một thay đổi bị rollback. Lỗi ở đây chỉ log: mất email không được làm hỏng luồng xác nhận/huỷ.
 */
@Slf4j
@Component
public class BookingEventPublisher {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final BookingRepository bookingRepository;
  private final PassengerRepository passengerRepository;
  private final FlightClient flightClient;
  private final PaymentClient paymentClient;
  private final Map<BookingStatus, String> topics;

  @SuppressWarnings("checkstyle:ParameterNumber")
  public BookingEventPublisher(final KafkaTemplate<String, Object> kafkaTemplate,
      final BookingRepository bookingRepository, final PassengerRepository passengerRepository,
      final FlightClient flightClient, final PaymentClient paymentClient,
      @Value("${kafka.topics.booking-reservation-confirmed}") final String confirmedTopic,
      @Value("${kafka.topics.booking-reservation-cancelled}") final String cancelledTopic,
      @Value("${kafka.topics.booking-reservation-expired}") final String expiredTopic) {
    this.kafkaTemplate = kafkaTemplate;
    this.bookingRepository = bookingRepository;
    this.passengerRepository = passengerRepository;
    this.flightClient = flightClient;
    this.paymentClient = paymentClient;
    this.topics = Map.of(BookingStatus.CONFIRMED, confirmedTopic, BookingStatus.CANCELLED, cancelledTopic,
        BookingStatus.EXPIRED, expiredTopic);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onStatusChanged(final BookingStatusChangedEvent change) {
    final String topic = this.topics.get(change.status());
    if (topic == null) {
      return;
    }
    try {
      final Booking booking = this.bookingRepository.findById(change.bookingId()).orElse(null);
      if (booking == null || booking.getContactInfo() == null || booking.getContactInfo().getEmail() == null) {
        log.warn("Skip booking event: no contact email (bookingId={}, status={})", change.bookingId(), change.status());
        return;
      }
      final BookingReservationEvent event = this.toEvent(booking, change);
      this.kafkaTemplate.send(topic, String.valueOf(booking.getId()), event).whenComplete((result, ex) -> {
        if (ex != null) {
          log.error("Failed to publish booking event eventId={} to {} (bookingId={})", event.eventId(), topic,
              booking.getId(), ex);
        } else {
          log.info("Published booking event eventId={} to {} (bookingId={})", event.eventId(), topic, booking.getId());
        }
      });
    } catch (final RuntimeException ex) {
      // vd. broker không phản hồi metadata trong max.block.ms
      log.error("Could not publish booking event (bookingId={}, status={}): {}", change.bookingId(), change.status(),
          ex.getMessage(), ex);
    }
  }

  private BookingReservationEvent toEvent(final Booking booking, final BookingStatusChangedEvent change) {
    final FlightInstanceResponse flight = this.fetchFlight(booking.getFlightInstanceId());
    final PaymentDTO payment = this.fetchPayment(booking.getId());
    final List<String> passengerNames = this.passengerRepository.findByBookingIdIn(List.of(booking.getId())).stream()
        .map(BookingEventPublisher::fullName)
        .toList();
    return BookingReservationEvent.of(booking.getId(), booking.getBookingReference(), change.status(),
        booking.getContactInfo().getEmail(),
        flight != null ? flight.getFlightNumber() : null,
        flight != null && flight.getDepartureAirport() != null ? flight.getDepartureAirport().getIataCode() : null,
        flight != null && flight.getArrivalAirport() != null ? flight.getArrivalAirport().getIataCode() : null,
        flight != null ? flight.getDepartureDateTime() : null,
        payment != null ? payment.getAmount() : null,
        passengerNames, change.refundAmount(), change.refundStatus());
  }

  // Làm giàu dữ liệu cho email: service khác lỗi thì email vẫn gửi, chỉ thiếu phần đó.
  private FlightInstanceResponse fetchFlight(final UUID flightInstanceId) {
    if (flightInstanceId == null) {
      return null;
    }
    try {
      return this.flightClient.getFlightInstancesByIds(List.of(flightInstanceId)).getData().get(flightInstanceId);
    } catch (final RuntimeException ex) {
      log.warn("Flight lookup failed for booking event (flightInstanceId={}): {}", flightInstanceId, ex.getMessage());
      return null;
    }
  }

  private PaymentDTO fetchPayment(final UUID bookingId) {
    try {
      return this.paymentClient.getPaymentsByBookingIds(List.of(bookingId)).getData().get(bookingId);
    } catch (final RuntimeException ex) {
      log.warn("Payment lookup failed for booking event (bookingId={}): {}", bookingId, ex.getMessage());
      return null;
    }
  }

  // Họ trước tên như vé và UI ("Nguyễn An"); tên rỗng không để lại khoảng trắng hay "null".
  private static String fullName(final Passenger passenger) {
    return Stream.of(passenger.getLastName(), passenger.getFirstName())
        .filter(part -> part != null && !part.isBlank())
        .collect(Collectors.joining(" "));
  }
}
