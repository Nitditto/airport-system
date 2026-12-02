package com.nitditto.service.impl;

import com.nitditto.model.Notification;
import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.repository.NotificationRepository;
import com.nitditto.service.NotificationRecordService;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class NotificationRecordServiceImpl implements NotificationRecordService {

  private static final int MAX_ERROR_LENGTH = 500;

  private final NotificationRepository notificationRepository;
  private final Clock clock;

  @Override
  public Optional<Notification> begin(final BookingReservationEvent event, final NotificationType type,
      final String subject) {
    final Optional<Notification> existing = this.notificationRepository.findByEventId(event.eventId());
    if (existing.isPresent()) {
      final Notification notification = existing.get();
      if (notification.getStatus() == NotificationStatus.SENT) {
        return Optional.empty();
      }
      notification.setAttempts(notification.getAttempts() + 1);
      return Optional.of(notification);
    }
    // Cùng bookingId luôn vào cùng partition nên một event không bị hai consumer xử lý song song;
    // unique(event_id) vẫn là lưới an toàn cuối cùng.
    return Optional.of(this.notificationRepository.saveAndFlush(Notification.builder()
        .eventId(event.eventId())
        .type(type)
        .bookingId(event.bookingId())
        .recipient(event.contactEmail())
        .subject(subject)
        .status(NotificationStatus.PENDING)
        .attempts(1)
        .build()));
  }

  @Override
  public void markSent(final UUID notificationId) {
    this.notificationRepository.findById(notificationId).ifPresent(notification -> {
      notification.setStatus(NotificationStatus.SENT);
      notification.setSentAt(this.clock.instant());
      notification.setLastError(null);
    });
  }

  @Override
  public void markFailed(final UUID notificationId, final String error) {
    this.notificationRepository.findById(notificationId).ifPresent(notification -> {
      notification.setStatus(NotificationStatus.FAILED);
      notification.setLastError(error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH)));
    });
  }
}
