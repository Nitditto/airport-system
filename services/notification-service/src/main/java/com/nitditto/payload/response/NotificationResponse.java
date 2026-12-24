package com.nitditto.payload.response;

import com.nitditto.model.Notification;
import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(UUID id, UUID eventId, NotificationType type, UUID bookingId, String recipient,
    String subject, NotificationStatus status, int attempts, String lastError, Instant createdAt, Instant sentAt) {

  public static NotificationResponse of(final Notification notification) {
    return new NotificationResponse(notification.getId(), notification.getEventId(), notification.getType(),
        notification.getBookingId(), notification.getRecipient(), notification.getSubject(),
        notification.getStatus(), notification.getAttempts(), notification.getLastError(),
        notification.getCreatedAt(), notification.getSentAt());
  }
}
