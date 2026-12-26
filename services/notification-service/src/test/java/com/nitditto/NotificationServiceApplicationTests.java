package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.NotificationDeliveryException;
import com.nitditto.model.Notification;
import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.PasswordResetRequestedEvent;
import com.nitditto.repository.NotificationRepository;
import com.nitditto.service.NotificationService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Tích hợp thật: Kafka nhúng → JsonDeserializer → BookingReservationConsumer → NotificationService → MySQL test DB →
 * Thymeleaf. Chỉ JavaMailSender được mock để quan sát email gửi đi.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_notification_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "notification.retry.interval-ms=100",
    "notification.retry.max-retries=1"
})
@EmbeddedKafka(partitions = 1, topics = {NotificationServiceApplicationTests.CONFIRMED},
    bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class NotificationServiceApplicationTests {

  static final String CONFIRMED = "booking.reservation.confirmed";

  @Autowired
  private EmbeddedKafkaBroker broker;
  @Autowired
  private NotificationService notificationService;
  @Autowired
  private NotificationRepository notificationRepository;
  @MockitoBean
  private JavaMailSender mailSender;

  @BeforeEach
  void setUp() {
    this.notificationRepository.deleteAll();
    reset(this.mailSender);
    when(this.mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
  }

  private static BookingReservationEvent event() {
    return BookingReservationEvent.of(UUID.randomUUID(), "BKABC123", BookingStatus.CONFIRMED, "khach@example.com",
        "VN123", "HAN", "SGN", LocalDateTime.of(2026, 12, 1, 6, 15), 1_500_000d, List.of("Nguyen An"), null, null);
  }

  @Test
  void eventFromKafka_sendsHtmlEmail_andRecordsSent() throws Exception {
    final Map<String, Object> props = new HashMap<>();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, this.broker.getBrokersAsString());
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
    final KafkaTemplate<String, Object> producer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    final BookingReservationEvent event = event();

    producer.send(CONFIRMED, event.bookingId().toString(), event).get();

    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> verify(this.mailSender).send(sent.capture()));
    final MimeMessage message = sent.getValue();
    assertThat(message.getSubject()).isEqualTo("Xác nhận đặt vé BKABC123");
    assertThat(message.getAllRecipients()[0].toString()).isEqualTo("khach@example.com");
    assertThat((String) message.getContent()).contains("BKABC123", "HAN", "SGN", "Nguyen An", "06:15", "01/12/2026", "http://localhost:5173/bookings");
    await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
        assertThat(this.notificationRepository.findByEventId(event.eventId()))
            .get().extracting(Notification::getStatus).isEqualTo(NotificationStatus.SENT));
  }

  @Test
  void cancelledEmail_explainsRefund() throws Exception {
    final BookingReservationEvent paid = BookingReservationEvent.of(UUID.randomUUID(), "BKREF001",
        BookingStatus.CANCELLED, "khach@example.com", "VN123", "HAN", "SGN", LocalDateTime.of(2026, 12, 1, 6, 15),
        1_500_000d, List.of("Nguyen An"), 1_200_000d, RefundStatus.PENDING);
    final BookingReservationEvent unpaid = BookingReservationEvent.of(UUID.randomUUID(), "BKREF002",
        BookingStatus.CANCELLED, "khach@example.com", "VN123", "HAN", "SGN", null, 1_500_000d, List.of(), null, null);

    this.notificationService.notifyBooking(paid, NotificationType.BOOKING_CANCELLED);
    this.notificationService.notifyBooking(unpaid, NotificationType.BOOKING_CANCELLED);

    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(this.mailSender, times(2)).send(sent.capture());
    assertThat((String) sent.getAllValues().get(0).getContent())
        .contains("Yêu cầu hoàn 1.200.000", "Đã thanh toán", "1.500.000");
    assertThat((String) sent.getAllValues().get(1).getContent())
        .contains("Đơn chưa thanh toán").doesNotContain("Đã thanh toán");
  }

  @Test
  void smtpKeepsFailing_messageGoesToDeadLetterTopic_withReason() throws Exception {
    doThrow(new MailSendException("smtp down")).when(this.mailSender).send(any(MimeMessage.class));
    final BookingReservationEvent event = event();

    this.producer(JsonSerializer.class).send(CONFIRMED, event.bookingId().toString(), event).get();

    final ConsumerRecord<String, String> dead = this.readOne(CONFIRMED + ".dlt", event.bookingId().toString());
    assertThat(dead.key()).isEqualTo(event.bookingId().toString());
    assertThat(dead.value()).contains(event.eventId().toString(), "BKABC123");
    assertThat(new String(dead.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_FQCN).value()))
        .contains("ListenerExecutionFailedException");
    // 1 lần đầu + 1 lần thử lại (notification.retry.max-retries=1) rồi mới sang DLT.
    verify(this.mailSender, times(2)).send(any(MimeMessage.class));
  }

  @Test
  void unreadablePayload_goesToDeadLetterTopic_withoutRetry() throws Exception {
    this.producer(StringSerializer.class).send(CONFIRMED, "bad-key", "{not json").get();

    final ConsumerRecord<String, String> dead = this.readOne(CONFIRMED + ".dlt", "bad-key");
    assertThat(dead.value()).isEqualTo("{not json");
    verify(this.mailSender, never()).send(any(MimeMessage.class));
  }

  private KafkaTemplate<String, Object> producer(final Class<?> valueSerializer) {
    final Map<String, Object> props = new HashMap<>();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, this.broker.getBrokersAsString());
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, valueSerializer);
    return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
  }

  // DLT dùng chung giữa các test: lọc theo key, đọc từ đầu bằng group mới mỗi lần.
  private ConsumerRecord<String, String> readOne(final String topic, final String key) {
    final Map<String, Object> props = new HashMap<>();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, this.broker.getBrokersAsString());
    props.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-reader-" + UUID.randomUUID());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
        new StringDeserializer()).createConsumer()) {
      consumer.subscribe(List.of(topic));
      final long deadline = System.currentTimeMillis() + 30_000;
      while (System.currentTimeMillis() < deadline) {
        for (final ConsumerRecord<String, String> rec : consumer.poll(Duration.ofMillis(500))) {
          if (key.equals(rec.key())) {
            return rec;
          }
        }
      }
    }
    throw new AssertionError("No record on " + topic);
  }

  @Test
  void paymentFailedAndRefundedEmails_explainWhatHappenedToTheMoney() throws Exception {
    final BookingReservationEvent failed = BookingReservationEvent.of(UUID.randomUUID(), "BKPAY001",
        BookingStatus.PENDING, "khach@example.com", "VN123", "HAN", "SGN", LocalDateTime.of(2026, 12, 1, 6, 15),
        1_500_000d, List.of("Nguyen An"), null, null);
    final BookingReservationEvent refunded = BookingReservationEvent.of(UUID.randomUUID(), "BKREF003",
        BookingStatus.CANCELLED, "khach@example.com", "VN123", "HAN", "SGN", LocalDateTime.of(2026, 12, 1, 6, 15),
        1_500_000d, List.of("Nguyen An"), 1_200_000d, RefundStatus.SUCCESS);

    this.notificationService.notifyBooking(failed, NotificationType.PAYMENT_FAILED);
    this.notificationService.notifyBooking(refunded, NotificationType.BOOKING_REFUNDED);

    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(this.mailSender, times(2)).send(sent.capture());
    assertThat(sent.getAllValues().get(0).getSubject()).isEqualTo("Thanh toán cho đặt chỗ BKPAY001 chưa thành công");
    assertThat((String) sent.getAllValues().get(0).getContent()).contains("chưa bị trừ tiền").doesNotContain("Đã thanh toán");
    assertThat(sent.getAllValues().get(1).getSubject()).isEqualTo("Đã hoàn tiền cho đặt chỗ BKREF003");
    assertThat((String) sent.getAllValues().get(1).getContent()).contains("Đã hoàn 1.200.000");
  }

  @Test
  void passwordReset_sendsLinkWithToken_andSkipsExpiredLinks() throws Exception {
    final java.time.Instant now = java.time.Instant.now();
    final PasswordResetRequestedEvent live = PasswordResetRequestedEvent.of(now, UUID.randomUUID(), "an@example.com",
        "Nguyen An", "tok_ABC-123", now.plus(Duration.ofMinutes(30)));
    final PasswordResetRequestedEvent expired = PasswordResetRequestedEvent.of(now, UUID.randomUUID(),
        "an@example.com", "Nguyen An", "tok_OLD", now.minusSeconds(1));

    this.notificationService.notifyPasswordReset(live);
    this.notificationService.notifyPasswordReset(expired);

    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(this.mailSender, times(1)).send(sent.capture());
    assertThat(sent.getValue().getSubject()).isEqualTo("Đặt lại mật khẩu SkyLine");
    assertThat((String) sent.getValue().getContent())
        .contains("Nguyen An", "http://localhost:5173/reset-password?token=tok_ABC-123");
    assertThat(this.notificationRepository.findByEventId(live.eventId())).get()
        .extracting(Notification::getType).isEqualTo(NotificationType.PASSWORD_RESET);
  }

  @Test
  void bookingLookup_sendsOneTimeLinkToContactEmail() throws Exception {
    final java.time.Instant now = java.time.Instant.now();
    final com.nitditto.payload.event.BookingLookupRequestedEvent event =
        com.nitditto.payload.event.BookingLookupRequestedEvent.of(now, UUID.randomUUID(), "BK7QX2A1",
            "an@example.com", "look_XYZ-9", now.plus(Duration.ofMinutes(30)));

    this.notificationService.notifyBookingLookup(event);

    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(this.mailSender, times(1)).send(sent.capture());
    assertThat(sent.getValue().getSubject()).isEqualTo("Link xem đặt chỗ BK7QX2A1");
    assertThat((String) sent.getValue().getContent())
        .contains("BK7QX2A1", "http://localhost:5173/booking-lookup?token=look_XYZ-9");
    assertThat(this.notificationRepository.findByEventId(event.eventId())).get()
        .extracting(Notification::getType).isEqualTo(NotificationType.BOOKING_LOOKUP);
  }

  @Test
  void sameEventTwice_sendsOnlyOneEmail() {
    final BookingReservationEvent event = event();

    this.notificationService.notifyBooking(event, NotificationType.BOOKING_CONFIRMED);
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_CONFIRMED);

    verify(this.mailSender, times(1)).send(any(MimeMessage.class));
    assertThat(this.notificationRepository.count()).isEqualTo(1);
  }

  @Test
  void smtpFailure_recordsFailed_andRethrows_thenRetrySucceeds() {
    final BookingReservationEvent event = event();
    doThrow(new MailSendException("smtp down")).when(this.mailSender).send(any(MimeMessage.class));

    org.junit.jupiter.api.Assertions.assertThrows(NotificationDeliveryException.class,
        () -> this.notificationService.notifyBooking(event, NotificationType.BOOKING_CONFIRMED));
    final Notification failed = this.notificationRepository.findByEventId(event.eventId()).orElseThrow();
    assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(failed.getLastError()).contains("smtp down");

    reset(this.mailSender);
    when(this.mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_CONFIRMED);

    verify(this.mailSender, atLeast(1)).send(any(MimeMessage.class));
    final Notification sent = this.notificationRepository.findByEventId(event.eventId()).orElseThrow();
    assertThat(sent.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(sent.getAttempts()).isEqualTo(2);
  }
}
