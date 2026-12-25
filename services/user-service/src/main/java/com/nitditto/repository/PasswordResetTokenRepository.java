package com.nitditto.repository;

import com.nitditto.model.PasswordResetToken;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {

  // Khoá hàng: hai request dùng cùng một link phải xếp hàng, request sau thấy usedAt.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<PasswordResetToken> findByTokenHash(String tokenHash);

  long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

  @Modifying
  @Query("update PasswordResetToken t set t.usedAt = :now where t.userId = :userId and t.usedAt is null")
  int invalidateAllByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
