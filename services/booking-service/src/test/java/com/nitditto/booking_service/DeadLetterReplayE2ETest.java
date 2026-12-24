package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.event.EventIds;
import com.nitditto.payload.event.PaymentTransactionSucceededEvent;
import com.nitditto.payload.response.DeadLetterReplayResponse;
import com.nitditto.payload.response.DeadLetterTopicResponse;
import com.nitditto.service.DeadLetterReplayService;
import com.nitditto.service.PaymentSettlementService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Message trong DLT được gửi lại vào topic gốc và consumer xử lý; lần replay sau không còn gì để gửi. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_booking_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false"
})
@EmbeddedKafka(partitions = 1, topics = {DeadLetterReplayE2ETest.SUCCEEDED, DeadLetterReplayE2ETest.SUCCEEDED_DLT},
    bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class DeadLetterReplayE2ETest {

  static final String SUCCEEDED = "payment.transaction.succeeded";
  static final String SUCCEEDED_DLT = SUCCEEDED + ".dlt";

  @Autowired
  private EmbeddedKafkaBroker broker;
  @Autowired
  private DeadLetterReplayService replayService;
  @MockitoBean
  private PaymentSettlementService paymentSettlementService;

  @Test
  void replaysDeadLetterIntoSourceTopic() throws Exception {
    final UUID bookingId = UUID.randomUUID();
    when(this.paymentSettlementService.settle(bookingId)).thenReturn(BookingStatus.CONFIRMED);
    final PaymentTransactionSucceededEvent event = new PaymentTransactionSucceededEvent(EventIds.newEventId(),
        Instant.now(), UUID.randomUUID(), bookingId, UUID.randomUUID(), 250.0, "14000001", null, LocalDateTime.now());
    final Map<String, Object> props = new HashMap<>();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, this.broker.getBrokersAsString());
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
    new KafkaTemplate<String, Object>(new DefaultKafkaProducerFactory<>(props))
        .send(SUCCEEDED_DLT, bookingId.toString(), event).get();

    assertThat(this.replayService.summary()).filteredOn(t -> t.topic().equals(SUCCEEDED))
        .extracting(DeadLetterTopicResponse::waiting).containsExactly(1L);

    final DeadLetterReplayResponse result = this.replayService.replay(SUCCEEDED, 100, UUID.randomUUID());

    assertThat(result.replayed()).isEqualTo(1);
    assertThat(result.remaining()).isZero();
    verify(this.paymentSettlementService, timeout(15_000)).settle(bookingId);
    assertThat(this.replayService.replay(SUCCEEDED, 100, UUID.randomUUID()).replayed()).isZero();
  }

  @Test
  void rejectsUnknownTopicAndBadMax() {
    assertThatThrownBy(() -> this.replayService.replay("booking.reservation.confirmed", 10, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.replayService.replay(SUCCEEDED, 501, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
  }
}
