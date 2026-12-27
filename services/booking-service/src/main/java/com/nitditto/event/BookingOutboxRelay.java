package com.nitditto.event;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.model.Passenger;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.service.TicketDetailsService;
import com.nitditto.service.impl.TicketDetailsServiceImpl;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.PassengerRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.errors.RetriableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Gửi các dòng outbox PENDING lên Kafka, cũ nhất trước; gửi được thì PUBLISHED, booking không có email thì SKIPPED.
 * Lỗi tạm thời của Kafka (broker chết, timeout: {@link RetriableException}) thì dừng lượt, giữ PENDING để lượt sau gửi
 * lại và không vượt thứ tự event của cùng booking. Lỗi vĩnh viễn (không có topic cho trạng thái, lỗi serialize, record
 * quá lớn) thì FAILED và đi tiếp, để một dòng hỏng không chặn cả hàng đợi; dòng FAILED giữ lại để tra (không bị dọn).
 *
 * <p>Làm giàu dữ liệu cho email (chuyến bay, payment, hành khách) theo lô, ngoài transaction; service khác lỗi thì
 * event vẫn đi, chỉ thiếu phần đó.
 *
 * <p>shortcut: chỉ an toàn khi chạy một instance booking-service. Nhiều instance sẽ cùng lấy một lô, gửi trùng (consumer
 * khử trùng theo eventId) và saveAll đè nhau; khi scale thì thêm ShedLock cho run()/cleanUp() (dependency mới, hỏi
 * trước) hoặc claim dòng bằng cột lease, không giữ transaction FOR UPDATE suốt lúc gọi Feign/Kafka.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "booking.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class BookingOutboxRelay {

  private static final long SEND_TIMEOUT_SECONDS = 10;
  private static final int MAX_ERROR_LENGTH = 500;

  private final BookingOutboxRepository outboxRepository;
  private final BookingRepository bookingRepository;
  private final PassengerRepository passengerRepository;
  private final FlightClient flightClient;
  private final PaymentClient paymentClient;
  private final TicketDetailsService ticketDetailsService;
  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final Map<BookingStatus, String> topics;
  private final Map<BookingOutboxEvent.Kind, String> kindTopics;
  private final Clock clock;
  private final int batchSize;
  private final Duration retention;

  @SuppressWarnings("checkstyle:ParameterNumber")
  public BookingOutboxRelay(final BookingOutboxRepository outboxRepository, final BookingRepository bookingRepository,
      final PassengerRepository passengerRepository, final FlightClient flightClient,
      final PaymentClient paymentClient, final TicketDetailsService ticketDetailsService,
      final KafkaTemplate<String, Object> kafkaTemplate, final Clock clock,
      @Value("${kafka.topics.booking-reservation-confirmed}") final String confirmedTopic,
      @Value("${kafka.topics.booking-reservation-cancelled}") final String cancelledTopic,
      @Value("${kafka.topics.booking-reservation-expired}") final String expiredTopic,
      @Value("${kafka.topics.booking-reservation-rescheduled}") final String rescheduledTopic,
      @Value("${kafka.topics.booking-reservation-payment-failed}") final String paymentFailedTopic,
      @Value("${kafka.topics.booking-reservation-refunded}") final String refundedTopic,
      @Value("${booking.outbox.batch-size:50}") final int batchSize,
      @Value("${booking.outbox.retention-days:7}") final long retentionDays) {
    this.outboxRepository = outboxRepository;
    this.bookingRepository = bookingRepository;
    this.passengerRepository = passengerRepository;
    this.flightClient = flightClient;
    this.paymentClient = paymentClient;
    this.ticketDetailsService = ticketDetailsService;
    this.kafkaTemplate = kafkaTemplate;
    this.clock = clock;
    this.topics = Map.of(BookingStatus.CONFIRMED, confirmedTopic, BookingStatus.CANCELLED, cancelledTopic,
        BookingStatus.EXPIRED, expiredTopic);
    this.kindTopics = Map.of(BookingOutboxEvent.Kind.FLIGHT_RESCHEDULED, rescheduledTopic,
        BookingOutboxEvent.Kind.PAYMENT_FAILED, paymentFailedTopic, BookingOutboxEvent.Kind.REFUND_SUCCEEDED,
        refundedTopic);
    this.batchSize = batchSize;
    this.retention = Duration.ofDays(retentionDays);
  }

  @Scheduled(fixedDelayString = "${booking.outbox.interval-ms:1000}")
  public void run() {
    try {
      this.publishPending();
    } catch (final RuntimeException ex) {
      log.error("Booking outbox relay failed: {}", ex.getMessage(), ex);
    }
  }

  @Scheduled(fixedDelayString = "${booking.outbox.cleanup-interval-ms:3600000}")
  public void cleanUp() {
    final int deleted = this.outboxRepository.deleteByStatusInBefore(
        List.of(BookingOutboxEvent.Status.PUBLISHED, BookingOutboxEvent.Status.SKIPPED),
        this.clock.instant().minus(this.retention));
    if (deleted > 0) {
      log.info("Deleted {} booking outbox row(s) older than {}", deleted, this.retention);
    }
  }

  /** Một lượt gửi; trả số dòng đã PUBLISHED. */
  public int publishPending() {
    final List<BookingOutboxEvent> batch = this.outboxRepository.findByStatusOrderByCreatedAtAscIdAsc(
        BookingOutboxEvent.Status.PENDING, PageRequest.of(0, this.batchSize));
    if (batch.isEmpty()) {
      return 0;
    }
    final Enrichment data = this.enrich(batch);
    final List<BookingOutboxEvent> done = new ArrayList<>(batch.size());
    int published = 0;
    for (final BookingOutboxEvent row : batch) {
      final Booking booking = data.bookings().get(row.getBookingId());
      if (booking == null || booking.getContactInfo() == null || booking.getContactInfo().getEmail() == null
          || booking.getContactInfo().getEmail().isBlank()) {
        log.warn("Skip booking outbox eventId={} bookingId={}: no contact email", row.getEventId(), row.getBookingId());
        row.setStatus(BookingOutboxEvent.Status.SKIPPED);
        done.add(row);
        continue;
      }
      done.add(row);
      final SendResult result = this.send(row, booking, data);
      if (result == SendResult.RETRY_LATER) {
        break;
      }
      if (result == SendResult.SENT) {
        row.setStatus(BookingOutboxEvent.Status.PUBLISHED);
        row.setPublishedAt(this.clock.instant());
        published++;
      }
    }
    this.outboxRepository.saveAll(done);
    return published;
  }

  private enum SendResult { SENT, RETRY_LATER, FAILED }

  private SendResult send(final BookingOutboxEvent row, final Booking booking, final Enrichment data) {
    row.setAttempts(row.getAttempts() + 1);
    final String topic = row.getKind() != null ? this.kindTopics.get(row.getKind())
        : this.topics.get(row.getBookingStatus());
    if (topic == null) {
      return this.permanentFailure(row, "No topic for booking status " + row.getBookingStatus());
    }
    try {
      this.kafkaTemplate.send(topic, row.getBookingId().toString(), this.toEvent(row, booking, data))
          .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      log.info("Published booking event eventId={} to {} (bookingId={})", row.getEventId(), topic, row.getBookingId());
      return SendResult.SENT;
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      return this.retryLater(row, topic, ex);
    } catch (final TimeoutException ex) {
      return this.retryLater(row, topic, ex);
    } catch (final ExecutionException | RuntimeException ex) {
      return isTransient(ex) ? this.retryLater(row, topic, ex) : this.permanentFailure(row, describe(ex));
    }
  }

  // Lỗi Kafka có thể tự hết (mất broker, timeout metadata...) mang RetriableException ở đâu đó trong chuỗi cause.
  private static boolean isTransient(final Throwable ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof RetriableException || cause instanceof TimeoutException) {
        return true;
      }
    }
    return false;
  }

  private SendResult retryLater(final BookingOutboxEvent row, final String topic, final Exception ex) {
    row.setLastError(truncate(describe(ex)));
    log.warn("Could not publish booking event eventId={} to {} (attempt {}), will retry: {}", row.getEventId(), topic,
        row.getAttempts(), row.getLastError());
    return SendResult.RETRY_LATER;
  }

  private SendResult permanentFailure(final BookingOutboxEvent row, final String reason) {
    row.setStatus(BookingOutboxEvent.Status.FAILED);
    row.setLastError(truncate(reason));
    log.error("Booking event eventId={} bookingId={} status={} cannot be published, marked FAILED: {}",
        row.getEventId(), row.getBookingId(), row.getBookingStatus(), reason);
    return SendResult.FAILED;
  }

  // Ghi nguyên nhân gốc ("TimeoutException: Topic ... not present in metadata"), không phải lớp bọc "Send failed".
  private static String describe(final Throwable ex) {
    Throwable root = ex;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    return root.getClass().getSimpleName() + ": " + root.getMessage();
  }

  private static String truncate(final String message) {
    return message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
  }

  private BookingReservationEvent toEvent(final BookingOutboxEvent row, final Booking booking, final Enrichment data) {
    final FlightInstanceResponse flight = data.flights().get(booking.getFlightInstanceId());
    final PaymentDTO payment = data.payments().get(booking.getId());
    return new BookingReservationEvent(row.getEventId(), row.getCreatedAt(), booking.getId(),
        booking.getBookingReference(), row.getBookingStatus(), booking.getContactInfo().getEmail(),
        flight != null ? flight.getFlightNumber() : null,
        flight != null && flight.getDepartureAirport() != null ? flight.getDepartureAirport().getIataCode() : null,
        flight != null && flight.getArrivalAirport() != null ? flight.getArrivalAirport().getIataCode() : null,
        flight != null ? flight.getDepartureDateTime() : null,
        booking.getTotalAmount() != null ? booking.getTotalAmount() : payment != null ? payment.getAmount() : null,
        data.passengerNames().getOrDefault(booking.getId(), List.of()),
        row.getRefundAmount(), row.getRefundStatus(),
        isConfirmation(row) ? data.ticketDetails().get(booking.getId()) : null);
  }

  private record Enrichment(Map<UUID, Booking> bookings, Map<UUID, List<String>> passengerNames,
      Map<UUID, FlightInstanceResponse> flights, Map<UUID, PaymentDTO> payments,
      Map<UUID, TicketDetails> ticketDetails) {
  }

  private static boolean isConfirmation(final BookingOutboxEvent row) {
    return row.getKind() == null && row.getBookingStatus() == BookingStatus.CONFIRMED;
  }

  // Mỗi loại dữ liệu một truy vấn/lời gọi batch (batch-size ≤ 200 nên không cần chia lô).
  private Enrichment enrich(final List<BookingOutboxEvent> batch) {
    final List<UUID> bookingIds = batch.stream().map(BookingOutboxEvent::getBookingId).distinct().toList();
    final Map<UUID, Booking> bookings = this.bookingRepository.findAllById(bookingIds).stream()
        .collect(Collectors.toMap(Booking::getId, Function.identity()));
    final Map<UUID, List<Passenger>> passengers = this.passengerRepository.findByBookingIdIn(bookingIds).stream()
        .collect(Collectors.groupingBy(Passenger::getBookingId));
    final Map<UUID, List<String>> names = passengers.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
        e -> e.getValue().stream().map(TicketDetailsServiceImpl::fullName).toList()));
    final List<UUID> flightIds = bookings.values().stream().map(Booking::getFlightInstanceId)
        .filter(Objects::nonNull).distinct().toList();
    final Map<UUID, FlightInstanceResponse> flights = this.fetchFlights(flightIds);
    // Chỉ email xác nhận đặt vé cần dữ liệu tấm vé; các event khác không tốn thêm lời gọi.
    final List<Booking> confirmed = batch.stream().filter(BookingOutboxRelay::isConfirmation)
        .map(row -> bookings.get(row.getBookingId())).filter(Objects::nonNull).distinct().toList();
    return new Enrichment(bookings, names, flights, this.fetchPayments(bookingIds),
        this.ticketDetailsService.load(confirmed, passengers, flights));
  }

  private Map<UUID, FlightInstanceResponse> fetchFlights(final List<UUID> flightIds) {
    if (flightIds.isEmpty()) {
      return Map.of();
    }
    try {
      return Objects.requireNonNullElse(this.flightClient.getFlightInstancesByIds(flightIds).getData(), Map.of());
    } catch (final RuntimeException ex) {
      log.warn("Flight lookup failed for booking outbox ({} flights): {}", flightIds.size(), ex.getMessage());
      return Map.of();
    }
  }

  private Map<UUID, PaymentDTO> fetchPayments(final List<UUID> bookingIds) {
    try {
      return Objects.requireNonNullElse(this.paymentClient.getPaymentsByBookingIds(bookingIds).getData(), Map.of());
    } catch (final RuntimeException ex) {
      log.warn("Payment lookup failed for booking outbox ({} bookings): {}", bookingIds.size(), ex.getMessage());
      return Map.of();
    }
  }
}
