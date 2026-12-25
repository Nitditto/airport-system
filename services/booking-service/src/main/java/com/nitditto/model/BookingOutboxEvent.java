package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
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

/**
 * Transactional outbox: booking đổi trạng thái thì một dòng được ghi CÙNG transaction, rồi BookingOutboxRelay mới gửi
 * Kafka. Service hay Kafka chết giữa chừng thì dòng vẫn còn và được gửi lại; {@code eventId} sinh một lần ở đây nên
 * consumer khử trùng được dù gửi lại bao nhiêu lần.
 *
 * <p>Cột trạng thái là varchar (không phải ENUM của MySQL) để thêm giá trị enum không cần migration.
 */
@Entity
@Table(name = "booking_outbox", indexes = {
    @Index(name = "idx_booking_outbox_status_created_at", columnList = "status, created_at"),
    @Index(name = "idx_booking_outbox_booking_created_at", columnList = "booking_id, created_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BookingOutboxEvent extends BaseEntity {

  /** FAILED = lỗi vĩnh viễn khi gửi (không phải Kafka tạm chết): không gửi lại, giữ để tra. */
  public enum Status { PENDING, PUBLISHED, SKIPPED, FAILED }

  /** Dòng không phải đổi trạng thái booking; null = đổi trạng thái (gửi theo {@code bookingStatus}). */
  public enum Kind { FLIGHT_RESCHEDULED, PAYMENT_FAILED, REFUND_SUCCEEDED }

  @Column(name = "event_id", columnDefinition = "binary(16)", nullable = false, unique = true)
  private UUID eventId;

  @Column(name = "booking_id", columnDefinition = "binary(16)", nullable = false)
  private UUID bookingId;

  @Enumerated(EnumType.STRING)
  @Column(name = "booking_status", columnDefinition = "varchar(20)", nullable = false)
  private BookingStatus bookingStatus;

  /** Chỉ khi huỷ: số tiền yêu cầu hoàn (null = chưa thanh toán, 0 = vé không được hoàn). */
  @Column(name = "refund_amount")
  private Double refundAmount;

  @Enumerated(EnumType.STRING)
  @Column(name = "refund_status", columnDefinition = "varchar(20)")
  private RefundStatus refundStatus;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", columnDefinition = "varchar(20)", nullable = false)
  private Status status;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "last_error", length = 500)
  private String lastError;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", columnDefinition = "varchar(30)")
  private Kind kind;
}
