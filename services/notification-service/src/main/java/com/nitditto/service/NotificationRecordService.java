package com.nitditto.service;

import com.nitditto.model.Notification;
import com.nitditto.model.NotificationType;
import java.util.Optional;
import java.util.UUID;

/** Ghi lịch sử gửi trong các transaction ngắn riêng, tách khỏi lời gọi SMTP. */
public interface NotificationRecordService {

  /** Bản ghi cho lần gửi này (tạo mới hoặc lần thử lại), hoặc rỗng nếu event đã được gửi xong trước đó. */
  Optional<Notification> begin(UUID eventId, NotificationType type, UUID bookingId, String recipient, String subject);

  void markSent(UUID notificationId);

  void markFailed(UUID notificationId, String error);
}
