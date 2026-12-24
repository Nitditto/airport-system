package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.nitditto.exception.BusinessException;
import com.nitditto.service.impl.DeadLetterReplayServiceImpl;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;

class DeadLetterReplayServiceImplTest {

  @SuppressWarnings("unchecked")
  private final DeadLetterReplayServiceImpl service = new DeadLetterReplayServiceImpl(
      mock(DefaultKafkaProducerFactory.class), mock(ApplicationEventPublisher.class), Clock.systemUTC(),
      "localhost:1", ".dlt", "flight-ops-service", "seat.inventory.changed");

  @Test
  void rejectsTopicOutsideThisService() {
    assertThatThrownBy(() -> this.service.replay("payment.transaction.succeeded", 10, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void rejectsMaxOutOfRange() {
    assertThatThrownBy(() -> this.service.replay("seat.inventory.changed", 0, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.replay("seat.inventory.changed", 501, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
  }
}
