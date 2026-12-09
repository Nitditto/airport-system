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

/** Chỉ lưu SHA-256 của token: lộ bảng này không lộ được phiên đăng nhập. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "refresh_tokens", indexes = {
    @Index(name = "idx_refresh_token_hash", columnList = "token_hash", unique = true),
    @Index(name = "idx_refresh_token_user_id", columnList = "user_id")
})
public class RefreshToken extends BaseEntity {

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "token_hash", nullable = false, length = 64)
  private String tokenHash;

  // Bản chụp User.tokenVersion lúc phát: khác bản hiện tại nghĩa là tài khoản đã bị khoá/đổi quyền.
  @Column(nullable = false)
  private int tokenVersion;

  @Column(nullable = false)
  private Instant expiresAt;

  private Instant revokedAt;
}
