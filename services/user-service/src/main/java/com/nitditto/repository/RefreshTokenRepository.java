package com.nitditto.repository;

import com.nitditto.model.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

  Optional<RefreshToken> findByTokenHash(String tokenHash);

  @Modifying
  @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
  int revokeAllByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

  // Dọn token hết hạn của chính user đó mỗi lần phát mới, nên không cần job dọn định kỳ.
  @Modifying
  @Query("delete from RefreshToken t where t.userId = :userId and t.expiresAt < :now")
  int deleteExpiredByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
