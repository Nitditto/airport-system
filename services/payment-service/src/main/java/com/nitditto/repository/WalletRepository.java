package com.nitditto.repository;

import com.nitditto.model.Wallet;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

  Optional<Wallet> findByUserId(UUID userId);

  // INSERT IGNORE: hai request đầu tiên cùng lúc chỉ tạo (và cấp tiền) một ví. Trả 1 nếu chính lần này tạo ra.
  @Modifying
  @Query(value = "insert ignore into wallets (id, user_id, balance, created_at, updated_at) "
      + "values (:userId, :userId, :balance, :now, :now)", nativeQuery = true)
  int insertIfAbsent(@Param("userId") UUID userId, @Param("balance") double balance, @Param("now") Instant now);

  // Trả 0 khi số dư sẽ âm.
  @Modifying(flushAutomatically = true)
  @Query("update Wallet w set w.balance = w.balance + :delta where w.userId = :userId and w.balance + :delta >= 0")
  int add(@Param("userId") UUID userId, @Param("delta") double delta);
}
