package com.nitditto.repository;

import com.nitditto.model.WalletEntry;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletEntryRepository extends JpaRepository<WalletEntry, UUID> {

  Page<WalletEntry> findByUserId(UUID userId, Pageable pageable);
}
