package com.nitditto.service;

import com.nitditto.payload.response.WalletEntryResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Ví ảo (tiền giả). Ví được mở với số dư ban đầu ở lần dùng đầu tiên, nên tài khoản cũ cũng có. */
public interface WalletService {

  double balanceOf(UUID userId);

  Page<WalletEntryResponse> entries(UUID userId, Pageable pageable);

  /** Ném BusinessException nếu số dư không đủ. Gọi trong transaction ghi payment. */
  void debit(UUID userId, double amount, UUID paymentId, UUID bookingId);

  /** Gọi trong transaction ghi refund. */
  void credit(UUID userId, double amount, UUID refundId, UUID bookingId);
}
