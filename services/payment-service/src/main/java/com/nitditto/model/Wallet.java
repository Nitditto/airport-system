package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Ví ảo của một người dùng. Số dư chỉ đổi bằng UPDATE nguyên tử ở {@code WalletRepository}, không set từ Java. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "wallets", uniqueConstraints = {
    @UniqueConstraint(name = "uk_wallet_user", columnNames = "user_id"),
    @UniqueConstraint(name = "uk_wallet_code", columnNames = "code") })
public class Wallet extends BaseEntity {

  @Column(name = "user_id", columnDefinition = "binary(16)", nullable = false)
  private UUID userId;

  @Column(name = "balance", nullable = false)
  private Double balance;

  @Column(name = "code", nullable = false, length = 11)
  private String code;
}
