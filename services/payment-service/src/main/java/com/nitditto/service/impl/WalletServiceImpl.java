package com.nitditto.service.impl;

import com.nitditto.enums.WalletEntryType;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Wallet;
import com.nitditto.model.WalletEntry;
import com.nitditto.client.UserClient;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.WalletDirection;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.AdminWalletResponse;
import com.nitditto.payload.response.WalletRecipientResponse;
import feign.FeignException;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import com.nitditto.payload.response.WalletEntryResponse;
import com.nitditto.payload.response.WalletResponse;
import com.nitditto.repository.WalletEntryRepository;
import com.nitditto.repository.WalletRepository;
import com.nitditto.service.WalletService;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
// READ_COMMITTED: request thua cuộc khi mở ví cùng lúc phải đọc được ví mà request kia vừa commit.
@Transactional(isolation = Isolation.READ_COMMITTED)
public class WalletServiceImpl implements WalletService {

  private static final double OPENING_BALANCE = 20_000_000.0;
  private static final double TOP_UP_LIMIT = 100_000_000.0;

  private final WalletRepository walletRepository;
  private final WalletEntryRepository entryRepository;
  private final Clock clock;
  private final UserClient userClient;
  private final ApplicationEventPublisher events;

  @Override
  public double balanceOf(final UUID userId) {
    return this.open(userId).getBalance();
  }

  @Override
  public WalletResponse walletOf(final UUID userId) {
    final Wallet wallet = this.open(userId);
    final double ticketSpend = Math.max(0, -this.entryRepository.netTicketAmount(userId));
    return new WalletResponse(this.walletRepository.balanceByUserId(userId), wallet.getCode(), ticketSpend);
  }

  @Override
  public void topUp(final UUID userId, final UUID requestId, final double amount) {
    requireWholeDong(amount);
    final Wallet wallet = this.open(userId);
    if (this.entryRepository.existsByTypeAndReferenceIdAndUserId(WalletEntryType.TOP_UP, requestId, userId)) {
      return;
    }
    // shortcut: hai lần nạp cùng lúc có thể vượt trần một chút; tiền ảo nên chưa khoá ví.
    if (wallet.getBalance() + amount > TOP_UP_LIMIT) {
      throw new BusinessException("Wallet balance limit exceeded");
    }
    this.walletRepository.add(userId, amount);
    this.record(userId, WalletEntryType.TOP_UP, amount, requestId, null, null, null);
  }

  @Override
  public void transfer(final UUID userId, final UUID requestId, final String toCode, final double amount,
      final String note) {
    requireWholeDong(amount);
    final Wallet from = this.open(userId);
    if (this.entryRepository.existsByTypeAndReferenceIdAndUserId(WalletEntryType.TRANSFER_OUT, requestId, userId)) {
      return;
    }
    final Wallet to = this.recipientWallet(userId, toCode);
    final String message = note == null || note.isBlank() ? null : note.strip();
    // Luôn khoá hai dòng ví theo cùng thứ tự để hai lệnh chuyển ngược chiều không deadlock.
    if (userId.compareTo(to.getUserId()) < 0) {
      this.take(userId, amount);
      this.walletRepository.add(to.getUserId(), amount);
    } else {
      this.walletRepository.add(to.getUserId(), amount);
      this.take(userId, amount);
    }
    this.record(userId, WalletEntryType.TRANSFER_OUT, -amount, requestId, null, to.getCode(), message);
    this.record(to.getUserId(), WalletEntryType.TRANSFER_IN, amount, requestId, null, from.getCode(), message);
  }

  // Gọi user-service ngoài transaction để không giữ kết nối DB trong lúc chờ.
  @Override
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public WalletRecipientResponse recipient(final UUID userId, final String code) {
    final Wallet to = this.recipientWallet(userId, code);
    final UserDTO owner = this.userClient.getUsersByIds(List.of(to.getUserId())).getBody().getData().get(to.getUserId());
    return new WalletRecipientResponse(to.getCode(), owner == null ? null : owner.getFullName());
  }

  @Override
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public Page<AdminWalletResponse> adminWallets(final String code, final List<UUID> userIds, final Pageable pageable) {
    final Page<Wallet> wallets = userIds != null ? this.walletRepository.findByUserIdIn(userIds, pageable)
        : code != null && !code.isBlank()
            ? this.walletRepository.findByCodeContaining(code.strip().toUpperCase(Locale.ROOT), pageable)
            : this.walletRepository.findAll(pageable);
    final Map<UUID, UserDTO> owners = this.owners(wallets.map(Wallet::getUserId).getContent());
    return wallets.map(wallet -> toAdmin(wallet, wallet.getBalance(), owners.get(wallet.getUserId())));
  }

  @Override
  public Page<WalletEntryResponse> adminEntries(final UUID userId, final Pageable pageable) {
    this.existing(userId);
    return this.entryRepository.findByUserId(userId, pageable).map(WalletServiceImpl::toResponse);
  }

  @Override
  public AdminWalletResponse adjust(final UUID actorId, final UUID userId, final UUID requestId, final double amount,
      final String reason) {
    requireWholeDong(amount);
    if (amount == 0) {
      throw new BusinessException("Amount must not be zero");
    }
    final Wallet wallet = this.existing(userId);
    if (!this.entryRepository.existsByTypeAndReferenceIdAndUserId(WalletEntryType.ADJUSTMENT, requestId, userId)) {
      if (this.walletRepository.add(userId, amount) == 0) {
        throw new BusinessException("Insufficient wallet balance");
      }
      this.record(userId, WalletEntryType.ADJUSTMENT, amount, requestId, null, null, reason.strip());
      this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
          "WALLET_ADJUSTED", "WALLET", userId, null, Map.of("walletCode", wallet.getCode(), "amount",
              String.valueOf((long) amount), "reason", reason.strip())));
    }
    return toAdmin(wallet, this.walletRepository.balanceByUserId(userId), null);
  }

  @Override
  public Page<WalletEntryResponse> entries(final UUID userId, final WalletDirection direction,
      final Pageable pageable) {
    this.open(userId);
    final Page<WalletEntry> page = direction == null ? this.entryRepository.findByUserId(userId, pageable)
        : direction == WalletDirection.IN
            ? this.entryRepository.findByUserIdAndAmountGreaterThan(userId, 0.0, pageable)
            : this.entryRepository.findByUserIdAndAmountLessThan(userId, 0.0, pageable);
    return page.map(WalletServiceImpl::toResponse);
  }

  @Override
  public void debit(final UUID userId, final double amount, final UUID paymentId, final UUID bookingId) {
    this.open(userId);
    this.take(userId, amount);
    this.record(userId, WalletEntryType.PAYMENT, -amount, paymentId, bookingId, null, null);
  }

  @Override
  public void credit(final UUID userId, final double amount, final UUID refundId, final UUID bookingId) {
    this.open(userId);
    this.walletRepository.add(userId, amount);
    this.record(userId, WalletEntryType.REFUND, amount, refundId, bookingId, null, null);
  }

  private Wallet open(final UUID userId) {
    return this.walletRepository.findByUserId(userId).orElseGet(() -> {
      if (this.walletRepository.insertIfAbsent(userId, newCode(), OPENING_BALANCE, this.clock.instant()) == 1) {
        this.record(userId, WalletEntryType.TOP_UP, OPENING_BALANCE, userId, null, null, null);
      }
      return this.walletRepository.findByUserId(userId).orElseThrow();
    });
  }

  // shortcut: 32 bit ngẫu nhiên, trùng mã thì lần mở đó lỗi và lần sau sinh mã khác; đông người dùng thì nối dài mã.
  private static String newCode() {
    return "SL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
  }

  private void take(final UUID userId, final double amount) {
    if (this.walletRepository.add(userId, -amount) == 0) {
      throw new BusinessException("Insufficient wallet balance");
    }
  }

  private static void requireWholeDong(final double amount) {
    if (amount % 1 != 0) {
      throw new BusinessException("Amount must be a whole number of VND");
    }
  }

  private void record(final UUID userId, final WalletEntryType type, final double amount, final UUID referenceId,
      final UUID bookingId, final String counterpartyCode, final String note) {
    this.entryRepository.save(WalletEntry.builder().userId(userId).type(type).amount(amount)
        .referenceId(referenceId).bookingId(bookingId).counterpartyCode(counterpartyCode).note(note).build());
  }

  private Wallet recipientWallet(final UUID userId, final String code) {
    final Wallet to = this.walletRepository.findByCode(code.strip().toUpperCase(Locale.ROOT))
        .orElseThrow(() -> new BusinessException("Recipient wallet not found"));
    if (to.getUserId().equals(userId)) {
      throw new BusinessException("Cannot transfer to your own wallet");
    }
    return to;
  }

  private Wallet existing(final UUID userId) {
    return this.walletRepository.findByUserId(userId)
        .orElseThrow(() -> new ResourceNotFoundException("Wallet", "userId", userId));
  }

  // Thiếu tên chủ ví vẫn phải xem và điều chỉnh được ví.
  private Map<UUID, UserDTO> owners(final List<UUID> userIds) {
    if (userIds.isEmpty()) {
      return Map.of();
    }
    try {
      return this.userClient.getUsersByIds(userIds).getBody().getData();
    } catch (final FeignException ex) {
      log.warn("Could not load wallet owners", ex);
      return Map.of();
    }
  }

  private static AdminWalletResponse toAdmin(final Wallet wallet, final double balance, final UserDTO owner) {
    return new AdminWalletResponse(wallet.getUserId(), wallet.getCode(), balance,
        owner == null ? null : owner.getFullName(), owner == null ? null : owner.getEmail(), wallet.getCreatedAt());
  }

  private static WalletEntryResponse toResponse(final WalletEntry entry) {
    return new WalletEntryResponse(entry.getId(), entry.getType(), entry.getAmount(), entry.getBookingId(),
        entry.getCreatedAt(), entry.getCounterpartyCode(), entry.getNote());
  }
}
