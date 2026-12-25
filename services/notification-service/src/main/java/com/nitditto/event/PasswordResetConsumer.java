package com.nitditto.event;

import com.nitditto.payload.event.PasswordResetRequestedEvent;
import com.nitditto.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PasswordResetConsumer {

  private final NotificationService notificationService;

  @KafkaListener(topics = "${kafka.topics.password-reset-requested}", groupId = "${spring.application.name}")
  public void onPasswordResetRequested(final PasswordResetRequestedEvent event) {
    this.notificationService.notifyPasswordReset(event);
  }
}
