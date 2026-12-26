package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Link xem booking không cần đăng nhập. Chỉ lưu SHA-256 của token; số dòng của booking trong một giờ là giới hạn. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "booking_lookup_tokens", indexes = {
    @Index(name = "idx_booking_lookup_token_hash", columnList = "token_hash", unique = true),
    @Index(name = "idx_booking_lookup_booking_created", columnList = "booking_id, created_at")
})
public class BookingLookupToken extends BaseEntity {

  @Column(name = "booking_id", columnDefinition = "binary(16)", nullable = false)
  private UUID bookingId;

  @Column(name = "token_hash", nullable = false, length = 64)
  private String tokenHash;

  @Column(nullable = false)
  private Instant expiresAt;

  private Instant usedAt;
}
