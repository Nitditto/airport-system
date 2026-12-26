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

/**
 * Đổi sang ghế đắt hơn: khách trả phần chênh qua cổng thanh toán. payment-service coi id của đơn này như một bookingId
 * (một khoản cần thu riêng), nên kết quả thanh toán về booking-service với id này thay vì id booking.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "seat_change_orders", indexes = @Index(name = "idx_seat_change_booking_status",
    columnList = "booking_id, status"))
public class SeatChangeOrder extends BaseEntity {

  public enum Status {
    PENDING,
    COMPLETED,
    // Đã trả tiền nhưng không đổi được (ghế mất, đơn đã check-in hoặc huỷ): tiền được hoàn.
    FAILED
  }

  @Column(name = "booking_id", columnDefinition = "binary(16)", nullable = false)
  private UUID bookingId;

  @Column(name = "user_id", columnDefinition = "binary(16)", nullable = false)
  private UUID userId;

  @Column(name = "from_seat_instance_id", columnDefinition = "binary(16)", nullable = false)
  private UUID fromSeatInstanceId;

  @Column(name = "to_seat_instance_id", columnDefinition = "binary(16)", nullable = false)
  private UUID toSeatInstanceId;

  @Column(nullable = false)
  private Double amount;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", columnDefinition = "varchar(20)", nullable = false)
  private Status status;

  private Instant expiresAt;
}
