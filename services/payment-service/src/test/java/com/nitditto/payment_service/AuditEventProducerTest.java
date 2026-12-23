package com.nitditto.payment_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.event.AuditEventProducer;
import com.nitditto.payload.event.AuditEvent;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

class AuditEventProducerTest {

  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, Object> template = org.mockito.Mockito.mock(KafkaTemplate.class);
  private final AuditEventProducer producer = new AuditEventProducer(this.template, "audit.event.recorded");

  private static AuditEvent event(final UUID resourceId) {
    return AuditEvent.of(Instant.parse("2026-12-24T01:00:00Z"), UUID.randomUUID(), UserRole.ROLE_SYSTEM_ADMIN,
        "REFUND_RETRIED", "REFUND", resourceId, null, Map.of());
  }

  @Test
  void sendsToTopicKeyedByResourceId() {
    final UUID resourceId = UUID.randomUUID();
    final AuditEvent event = event(resourceId);
    when(this.template.send(eq("audit.event.recorded"), eq(resourceId.toString()), eq(event)))
        .thenReturn(CompletableFuture.<SendResult<String, Object>>completedFuture(null));

    this.producer.onAuditEvent(event);

    org.mockito.Mockito.verify(this.template).send("audit.event.recorded", resourceId.toString(), event);
  }

  @Test
  void keyFallsBackToEventIdWhenThereIsNoResource() {
    final AuditEvent event = event(null);
    when(this.template.send(eq("audit.event.recorded"), eq(event.eventId().toString()), eq(event)))
        .thenReturn(CompletableFuture.<SendResult<String, Object>>completedFuture(null));

    this.producer.onAuditEvent(event);

    org.mockito.Mockito.verify(this.template).send("audit.event.recorded", event.eventId().toString(), event);
  }

  @Test
  void brokerFailureDoesNotBreakTheCaller() {
    final AuditEvent event = event(UUID.randomUUID());
    when(this.template.send(eq("audit.event.recorded"), eq(event.resourceId().toString()), eq(event)))
        .thenThrow(new IllegalStateException("broker down"));

    this.producer.onAuditEvent(event);

    assertThat(event.action()).isEqualTo("REFUND_RETRIED");
  }
}
