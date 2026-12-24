package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.response.DeadLetterReplayResponse;
import com.nitditto.payload.response.DeadLetterTopicResponse;
import com.nitditto.repository.NotificationRepository;
import com.nitditto.service.DeadLetterReplayService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Message nằm trong DLT được gửi lại vào topic gốc, consumer xử lý và gửi email; lần replay sau không gửi lại. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_notification_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "notification.retry.interval-ms=100",
    "notification.retry.max-retries=1"
})
@EmbeddedKafka(partitions = 1, topics = {DeadLetterReplayE2ETest.CONFIRMED, DeadLetterReplayE2ETest.CONFIRMED_DLT},
    bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class DeadLetterReplayE2ETest {

  static final String CONFIRMED = "booking.reservation.confirmed";
  static final String CONFIRMED_DLT = CONFIRMED + ".dlt";

  @Autowired
  private EmbeddedKafkaBroker broker;
  @Autowired
  private DeadLetterReplayService replayService;
  @Autowired
  private NotificationRepository notificationRepository;
  @MockitoBean
  private JavaMailSender mailSender;

  @Test
  void replaysDeadLetterIntoSourceTopicOnce() throws Exception {
    when(this.mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
    final BookingReservationEvent event = BookingReservationEvent.of(UUID.randomUUID(), "BKDLT001",
        BookingStatus.CONFIRMED, "khach@example.com", "VN123", "HAN", "SGN", LocalDateTime.of(2026, 12, 1, 6, 15),
        1_500_000d, List.of("Nguyen An"), null, null);
    final Map<String, Object> props = new HashMap<>();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, this.broker.getBrokersAsString());
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
    // JsonSerializer gắn header __TypeId__ như producer thật; replay phải giữ header này.
    new KafkaTemplate<String, Object>(new DefaultKafkaProducerFactory<>(props))
        .send(CONFIRMED_DLT, event.bookingId().toString(), event).get();

    assertThat(this.replayService.summary()).filteredOn(t -> t.topic().equals(CONFIRMED))
        .extracting(DeadLetterTopicResponse::waiting).containsExactly(1L);

    final DeadLetterReplayResponse result = this.replayService.replay(CONFIRMED, 100, UUID.randomUUID());

    assertThat(result.replayed()).isEqualTo(1);
    assertThat(result.remaining()).isZero();
    await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> verify(this.mailSender).send(any(MimeMessage.class)));
    assertThat(this.notificationRepository.findByEventId(event.eventId())).isPresent();

    assertThat(this.replayService.replay(CONFIRMED, 100, UUID.randomUUID()).replayed()).isZero();
    verify(this.mailSender, times(1)).send(any(MimeMessage.class));
  }

  @Test
  void rejectsUnknownTopicAndBadMax() {
    assertThatThrownBy(() -> this.replayService.replay("audit.event.recorded", 10, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.replayService.replay(CONFIRMED, 0, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
  }
}
