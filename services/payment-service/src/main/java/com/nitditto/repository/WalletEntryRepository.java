package com.nitditto.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.nitditto.enums.WalletEntryType;
import com.nitditto.model.WalletEntry;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletEntryRepository extends JpaRepository<WalletEntry, UUID> {

  Page<WalletEntry> findByUserId(UUID userId, Pageable pageable);

  Page<WalletEntry> findByUserIdAndAmountGreaterThan(UUID userId, Double amount, Pageable pageable);

  Page<WalletEntry> findByUserIdAndAmountLessThan(UUID userId, Double amount, Pageable pageable);

  boolean existsByTypeAndReferenceIdAndUserId(WalletEntryType type, UUID referenceId, UUID userId);

  // Âm là tiền đang nằm trong vé.
  @Query("select coalesce(sum(e.amount), 0) from WalletEntry e where e.userId = :userId and e.type in "
      + "(com.nitditto.enums.WalletEntryType.PAYMENT, com.nitditto.enums.WalletEntryType.REFUND)")
  double netTicketAmount(@Param("userId") UUID userId);
}
