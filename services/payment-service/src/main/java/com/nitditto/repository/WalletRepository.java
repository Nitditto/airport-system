package com.nitditto.repository;

import com.nitditto.model.Wallet;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

  Optional<Wallet> findByUserId(UUID userId);

  Optional<Wallet> findByCode(String code);

  Page<Wallet> findByCodeContaining(String code, Pageable pageable);

  Page<Wallet> findByUserIdIn(Collection<UUID> userIds, Pageable pageable);

  // Đọc thẳng cột: entity đã nạp trong phiên không tự đổi sau câu UPDATE nguyên tử bên dưới.
  @Query("select w.balance from Wallet w where w.userId = :userId")
  double balanceByUserId(@Param("userId") UUID userId);

  // INSERT IGNORE: hai request đầu tiên cùng lúc chỉ tạo (và cấp tiền) một ví. Trả 1 nếu chính lần này tạo ra.
  @Modifying
  @Query(value = "insert ignore into wallets (id, user_id, code, balance, created_at, updated_at) "
      + "values (:userId, :userId, :code, :balance, :now, :now)", nativeQuery = true)
  int insertIfAbsent(@Param("userId") UUID userId, @Param("code") String code, @Param("balance") double balance,
      @Param("now") Instant now);

  // Trả 0 khi số dư sẽ âm.
  @Modifying(flushAutomatically = true)
  @Query("update Wallet w set w.balance = w.balance + :delta where w.userId = :userId and w.balance + :delta >= 0")
  int add(@Param("userId") UUID userId, @Param("delta") double delta);
}
