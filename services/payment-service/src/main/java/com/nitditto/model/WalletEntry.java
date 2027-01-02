package com.nitditto.model;

import com.nitditto.enums.WalletEntryType;
import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
// Unique (type, reference_id): mỗi payment chỉ trừ một lần, mỗi refund chỉ cộng một lần.
@Table(name = "wallet_entries",
    uniqueConstraints = @UniqueConstraint(name = "uk_wallet_entry_reference", columnNames = {"type", "reference_id"}),
    indexes = @Index(name = "idx_wallet_entry_user_created", columnList = "user_id, created_at"))
public class WalletEntry extends BaseEntity {

  @Column(name = "user_id", columnDefinition = "binary(16)", nullable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private WalletEntryType type;

  @Column(name = "amount", nullable = false)
  private Double amount;

  /** PAYMENT: paymentId; REFUND: refundId; TOP_UP: userId. */
  @Column(name = "reference_id", columnDefinition = "binary(16)", nullable = false)
  private UUID referenceId;

  // Chỉ có ở lệnh chuyển tiền: mã ví phía bên kia.
  @Column(name = "counterparty_code", length = 11)
  private String counterpartyCode;

  // Lời nhắn khi chuyển tiền, hoặc lý do quản trị viên điều chỉnh.
  @Column(name = "note", length = 100)
  private String note;

  @Column(name = "booking_id", columnDefinition = "binary(16)")
  private UUID bookingId;
}
