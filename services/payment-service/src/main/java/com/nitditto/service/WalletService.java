package com.nitditto.service;

import com.nitditto.enums.WalletDirection;
import com.nitditto.payload.response.AdminWalletResponse;
import com.nitditto.payload.response.WalletRecipientResponse;
import java.util.List;
import com.nitditto.payload.response.WalletEntryResponse;
import com.nitditto.payload.response.WalletResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Ví ảo (tiền giả). Ví được mở với số dư ban đầu ở lần dùng đầu tiên, nên tài khoản cũ cũng có. */
public interface WalletService {

  double balanceOf(UUID userId);

  WalletResponse walletOf(UUID userId);

  void topUp(UUID userId, UUID requestId, double amount);

  void transfer(UUID userId, UUID requestId, String toCode, double amount, String note);

  WalletRecipientResponse recipient(UUID userId, String code);

  Page<AdminWalletResponse> adminWallets(String code, List<UUID> userIds, Pageable pageable);

  Page<WalletEntryResponse> adminEntries(UUID userId, Pageable pageable);

  AdminWalletResponse adjust(UUID actorId, UUID userId, UUID requestId, double amount, String reason);

  Page<WalletEntryResponse> entries(UUID userId, WalletDirection direction, Pageable pageable);

  /** Ném BusinessException nếu số dư không đủ. Gọi trong transaction ghi payment. */
  void debit(UUID userId, double amount, UUID paymentId, UUID bookingId);

  /** Gọi trong transaction ghi refund. */
  void credit(UUID userId, double amount, UUID refundId, UUID bookingId);
}
