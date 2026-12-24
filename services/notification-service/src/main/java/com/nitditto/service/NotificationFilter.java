package com.nitditto.service;

import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import java.util.UUID;

/** Bộ lọc nhật ký email của admin; null = không lọc. {@code recipient} khớp một phần, không phân biệt hoa thường. */
public record NotificationFilter(NotificationStatus status, NotificationType type, UUID bookingId, String recipient) {
}
