package com.nitditto.event;

import com.nitditto.payload.event.AuditEvent;
import com.nitditto.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventConsumer {

  private final AuditService auditService;

  @KafkaListener(topics = "${kafka.topics.audit-event-recorded}", groupId = "${spring.application.name}")
  public void handleAuditEvent(final AuditEvent event) {
    this.auditService.record(event);
    log.info("Stored audit event eventId={} action={} actorId={}", event.eventId(), event.action(), event.actorId());
  }
}
