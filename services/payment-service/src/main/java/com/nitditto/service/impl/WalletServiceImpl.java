package com.nitditto.service.impl;

import com.nitditto.enums.WalletEntryType;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Wallet;
import com.nitditto.model.WalletEntry;
import com.nitditto.payload.response.WalletEntryResponse;
import com.nitditto.repository.WalletEntryRepository;
import com.nitditto.repository.WalletRepository;
import com.nitditto.service.WalletService;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
// READ_COMMITTED: request thua cuộc khi mở ví cùng lúc phải đọc được ví mà request kia vừa commit.
@Transactional(isolation = Isolation.READ_COMMITTED)
public class WalletServiceImpl implements WalletService {

  private static final double OPENING_BALANCE = 20_000_000.0;

  private final WalletRepository walletRepository;
  private final WalletEntryRepository entryRepository;
  private final Clock clock;

  @Override
  public double balanceOf(final UUID userId) {
    return this.open(userId).getBalance();
  }

  @Override
  public Page<WalletEntryResponse> entries(final UUID userId, final Pageable pageable) {
    this.open(userId);
    return this.entryRepository.findByUserId(userId, pageable).map(entry -> new WalletEntryResponse(entry.getId(),
        entry.getType(), entry.getAmount(), entry.getBookingId(), entry.getCreatedAt()));
  }

  @Override
  public void debit(final UUID userId, final double amount, final UUID paymentId, final UUID bookingId) {
    this.open(userId);
    if (this.walletRepository.add(userId, -amount) == 0) {
      throw new BusinessException("Insufficient wallet balance");
    }
    this.record(userId, WalletEntryType.PAYMENT, -amount, paymentId, bookingId);
  }

  @Override
  public void credit(final UUID userId, final double amount, final UUID refundId, final UUID bookingId) {
    this.open(userId);
    this.walletRepository.add(userId, amount);
    this.record(userId, WalletEntryType.REFUND, amount, refundId, bookingId);
  }

  private Wallet open(final UUID userId) {
    return this.walletRepository.findByUserId(userId).orElseGet(() -> {
      if (this.walletRepository.insertIfAbsent(userId, OPENING_BALANCE, this.clock.instant()) == 1) {
        this.record(userId, WalletEntryType.TOP_UP, OPENING_BALANCE, userId, null);
      }
      return this.walletRepository.findByUserId(userId).orElseThrow();
    });
  }

  private void record(final UUID userId, final WalletEntryType type, final double amount, final UUID referenceId,
      final UUID bookingId) {
    this.entryRepository.save(WalletEntry.builder().userId(userId).type(type).amount(amount)
        .referenceId(referenceId).bookingId(bookingId).build());
  }
}
