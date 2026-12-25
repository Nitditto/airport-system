package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Một email đã/đang gửi. {@code eventId} unique để event Kafka giao lại không sinh email thứ hai. */
@Entity
@Table(name = "notifications", indexes = {
    @Index(name = "idx_notifications_booking_id", columnList = "booking_id"),
    @Index(name = "idx_notifications_status_created_at", columnList = "status, created_at")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Notification extends BaseEntity {

  @Column(name = "event_id", columnDefinition = "binary(16)", nullable = false, unique = true)
  private UUID eventId;

  @Enumerated(EnumType.STRING)
  // varchar thay vì ENUM của MySQL: ddl-auto: update không thêm được giá trị mới vào ENUM đã có.
  @Column(name = "type", columnDefinition = "varchar(32)", nullable = false)
  private NotificationType type;

  @Column(name = "booking_id", columnDefinition = "binary(16)")
  private UUID bookingId;

  @Column(name = "recipient", nullable = false)
  private String recipient;

  @Column(name = "subject", nullable = false)
  private String subject;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 16, nullable = false)
  private NotificationStatus status;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "last_error", length = 500)
  private String lastError;

  @Column(name = "sent_at")
  private Instant sentAt;
}
