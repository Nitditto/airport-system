package com.nitditto.service.impl;

import com.nitditto.event.RefundSucceededEvent;
import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Payment;
import com.nitditto.model.Refund;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.RefundRequest;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.repository.PaymentRepository;
import com.nitditto.repository.RefundRepository;
import com.nitditto.service.RefundService;
import com.nitditto.service.WalletService;
import com.nitditto.service.gateway.RazorpayRefundService;
import com.nitditto.service.gateway.VNPayRefundService;
import com.nitditto.service.gateway.VNPayRefundService.Outcome;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hoàn tiền theo 3 bước TÁCH transaction, vì lời gọi cổng là HTTP chậm không được nằm trong transaction DB:
 * (1) ghi nhận yêu cầu PENDING (commit) → (2) gọi cổng → (3) ghi kết quả (commit).
 * Nếu tiến trình chết giữa (2) và (3) bản ghi còn PENDING mà tiền có thể đã hoàn: PENDING không bao giờ tự chạy lại,
 * admin đối chiếu rồi mới retry.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundServiceImpl implements RefundService {

  private static final DateTimeFormatter VNP_DATE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  private final PaymentRepository paymentRepository;
  private final RefundRepository refundRepository;
  private final VNPayRefundService vnPayRefundService;
  private final RazorpayRefundService razorpayRefundService;
  private final TransactionTemplate transactionTemplate;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final WalletService walletService;

  @Value("${razorpay.refund-enabled:false}")
  private boolean razorpayRefundEnabled;

  @Value("${vnpay.refund-enabled:false}")
  private boolean vnpayRefundEnabled;

  // Lâu hơn hẳn thời gian một lần gọi cổng: PENDING cũ hơn mốc này là bị bỏ dở, không còn tiến trình nào ghi kết quả.
  static final Duration STALE_PENDING = Duration.ofMinutes(15);

  @Override
  public RefundResponse requestRefund(final RefundRequest request) {
    final Intake intake = this.recordRequest(request);
    if (!intake.created()) {
      // Đã có yêu cầu cho payment này: trả lại nguyên trạng, không gọi cổng lần nữa.
      return toResponse(intake.refund());
    }
    return this.execute(intake.refund().getId(), request.getRequestedBy());
  }

  @Override
  public RefundResponse retry(final UUID refundId, final boolean confirmNotRefunded, final UUID actorId) {
    final Refund prepared = this.transactionTemplate.execute(status -> {
      final Refund refund = this.refundRepository.findById(refundId)
          .orElseThrow(() -> new ResourceNotFoundException("Refund", "id", refundId));
      if (refund.getStatus() == RefundStatus.SUCCESS) {
        return refund;
      }
      // FAILED không rõ kết quả, hoặc PENDING bị bỏ dở (tiến trình chết giữa lúc gọi cổng): tiền có thể đã hoàn.
      if ((refund.isOutcomeUnknown() || refund.getStatus() == RefundStatus.PENDING) && !confirmNotRefunded) {
        throw new BusinessException("The previous attempt may have refunded the customer. Check the payment gateway's merchant "
            + "portal, then retry with confirmNotRefunded=true");
      }
      refund.setStatus(RefundStatus.PENDING);
      return this.refundRepository.save(refund);
    });
    if (prepared.getStatus() == RefundStatus.SUCCESS) {
      return toResponse(prepared);
    }
    final RefundResponse result = this.execute(refundId, "admin-retry");
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN, "REFUND_RETRIED",
        "REFUND", refundId, null, Map.of("bookingId", String.valueOf(result.getBookingId()), "result",
            String.valueOf(result.getStatus()), "confirmNotRefunded", String.valueOf(confirmNotRefunded))));
    return result;
  }

  @Override
  public RefundResponse markSucceeded(final UUID refundId, final String providerTransactionNo, final String reason,
      final UUID actorId) {
    return this.transactionTemplate.execute(status -> {
      final Refund refund = this.refundRepository.findById(refundId)
          .orElseThrow(() -> new ResourceNotFoundException("Refund", "id", refundId));
      final RefundStatus previous = refund.getStatus();
      if (previous == RefundStatus.SUCCESS) {
        throw new BusinessException("The refund already succeeded");
      }
      if (previous == RefundStatus.PENDING
          && refund.getUpdatedAt().isAfter(this.clock.instant().minus(STALE_PENDING))) {
        throw new BusinessException("The refund is still being processed. Wait for its result before marking it");
      }
      refund.setStatus(RefundStatus.SUCCESS);
      refund.setProviderTransactionNo(providerTransactionNo);
      refund.setFailureReason(null);
      refund.setOutcomeUnknown(false);
      final Payment payment = this.paymentRepository.findById(refund.getPaymentId())
          .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", refund.getPaymentId()));
      markPaymentRefunded(payment, providerTransactionNo);
      this.creditWallet(payment, refund);
      this.paymentRepository.save(payment);
      // saveAndFlush: @Version chặn ngay tại đây nếu retry hoặc lần đánh dấu khác vừa đổi refund này.
      final Refund saved = this.refundRepository.saveAndFlush(refund);
      log.info("Refund {} marked succeeded manually for booking {} (provider transaction {})", refundId,
          refund.getBookingId(), providerTransactionNo);
      this.events.publishEvent(succeeded(refund));
      this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
          "REFUND_MARKED_SUCCEEDED", "REFUND", refundId, null, Map.of("bookingId", String.valueOf(refund.getBookingId()),
              "previousStatus", previous.name(), "providerTransactionNo", providerTransactionNo, "reason", reason)));
      return toResponse(saved);
    });
  }

  @Override
  public RefundResponse refundDuplicate(final UUID paymentId, final UUID actorId) {
    final Intake intake = this.recordDuplicate(paymentId);
    if (!intake.created()) {
      return toResponse(intake.refund());
    }
    final RefundResponse result = this.execute(intake.refund().getId(), "admin-duplicate");
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
        "DUPLICATE_PAYMENT_REFUNDED", "PAYMENT", paymentId, null, Map.of("bookingId",
            String.valueOf(result.getBookingId()), "refundId", String.valueOf(result.getRefundId()), "result",
            String.valueOf(result.getStatus()))));
    return result;
  }

  private Intake recordDuplicate(final UUID paymentId) {
    try {
      return this.transactionTemplate.execute(status -> {
        final Payment payment = this.paymentRepository.findById(paymentId)
            .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", paymentId));
        if (payment.getStatus() != PaymentStatus.DUPLICATE) {
          throw new BusinessException("Only a duplicate payment can be refunded here");
        }
        final Refund existing = this.refundRepository.findByPaymentId(paymentId).orElse(null);
        if (existing != null) {
          return new Intake(existing, false);
        }
        if (payment.getAmount() == null || payment.getAmount() <= 0) {
          throw new BusinessException("The duplicate payment has no amount to refund");
        }
        final Refund created = this.refundRepository.saveAndFlush(Refund.builder().paymentId(paymentId)
            .bookingId(payment.getBookingId()).userId(payment.getUserId()).amount(payment.getAmount())
            .reason("Duplicate payment").status(RefundStatus.PENDING).attempts(0).build());
        return new Intake(created, true);
      });
    } catch (final DataIntegrityViolationException race) {
      // Hai admin bấm cùng lúc: unique payment_id chặn bản thứ hai, bên thua trả về bản của bên thắng.
      return new Intake(this.transactionTemplate.execute(status -> this.refundRepository.findByPaymentId(paymentId)
          .orElseThrow(() -> race)), false);
    }
  }

  @Override
  public Page<RefundResponse> list(final RefundStatus status, final Pageable pageable) {
    final Page<Refund> page = status == null ? this.refundRepository.findAll(pageable)
        : this.refundRepository.findByStatus(status, pageable);
    return page.map(RefundServiceImpl::toResponse);
  }

  // ---- bước 1: ghi nhận ----

  private record Intake(Refund refund, boolean created) {
  }

  private Intake recordRequest(final RefundRequest request) {
    try {
      return this.transactionTemplate.execute(status -> {
        final Payment payment = this.paidPaymentOf(request.getBookingId());
        final Refund existing = this.refundRepository.findByPaymentId(payment.getId()).orElse(null);
        if (existing != null) {
          if (Math.abs(existing.getAmount() - request.getAmount()) > 0.0001) {
            throw new BusinessException("A refund of a different amount was already requested for this booking");
          }
          return new Intake(existing, false);
        }
        if (payment.getAmount() == null || request.getAmount() > payment.getAmount()) {
          throw new BusinessException("Refund amount exceeds the amount paid");
        }
        final Refund created = this.refundRepository.saveAndFlush(Refund.builder()
            .paymentId(payment.getId()).bookingId(payment.getBookingId()).userId(payment.getUserId())
            .amount(request.getAmount()).reason(request.getReason()).status(RefundStatus.PENDING).attempts(0)
            .build());
        return new Intake(created, true);
      });
    } catch (final DataIntegrityViolationException race) {
      // Hai request song song cùng payment: bên thua đọc lại bản ghi của bên thắng.
      final Refund existing = this.transactionTemplate.execute(status -> this.refundRepository
          .findByPaymentId(this.paidPaymentOf(request.getBookingId()).getId()).orElseThrow(() -> race));
      return new Intake(existing, false);
    }
  }

  private Payment paidPaymentOf(final UUID bookingId) {
    final List<Payment> paid = this.paymentRepository.findByBookingIdAndStatusIn(bookingId,
        List.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED));
    if (paid.isEmpty()) {
      throw new BusinessException("Booking has no successful payment to refund");
    }
    return paid.get(0);
  }

  // ---- bước 2 + 3: gọi cổng rồi ghi kết quả ----

  /** Đúng một trong {@code vnpay}/{@code razorpay}/{@code rejection} có giá trị, theo cổng của payment. */
  private record Prepared(UUID paymentId, PaymentGateway provider, VNPayRefundService.Command vnpay,
      RazorpayRefundService.Command razorpay, String rejection) {
  }

  private RefundResponse execute(final UUID refundId, final String requestedBy) {
    final Prepared prepared;
    try {
      prepared = this.transactionTemplate.execute(status -> this.prepare(refundId, requestedBy));
    } catch (final ObjectOptimisticLockingFailureException lost) {
      // Tiến trình khác đang thực hiện cùng refund: không gọi cổng lần nữa.
      return this.current(refundId);
    }
    if (prepared == null) {
      return this.current(refundId);
    }

    final VNPayRefundService.Result result;
    if (prepared.rejection() != null) {
      result = new VNPayRefundService.Result(Outcome.REJECTED, null, prepared.rejection(), null);
    } else if (prepared.provider() == PaymentGateway.WALLET) {
      // Không có cổng ngoài: record() cộng tiền vào ví ngay trong transaction ghi kết quả.
      result = new VNPayRefundService.Result(Outcome.SUCCESS, "00", "Credited to wallet", "WALLET-" + refundId);
    } else if (prepared.provider() == PaymentGateway.VNPAY) {
      result = this.vnPayRefundService.refund(prepared.vnpay());
    } else {
      result = this.razorpayRefundService.refund(prepared.razorpay());
    }

    return this.transactionTemplate.execute(status -> this.record(refundId, prepared.paymentId(), result));
  }

  private Prepared prepare(final UUID refundId, final String requestedBy) {
    final Refund refund = this.refundRepository.findById(refundId)
        .orElseThrow(() -> new ResourceNotFoundException("Refund", "id", refundId));
    if (refund.getStatus() != RefundStatus.PENDING) {
      return null;
    }
    final Payment payment = this.paymentRepository.findById(refund.getPaymentId())
        .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", refund.getPaymentId()));

    final String requestId = UUID.randomUUID().toString().replace("-", "");
    refund.setRequestId(requestId);
    refund.setAttempts(refund.getAttempts() + 1);
    this.refundRepository.saveAndFlush(refund);

    final boolean full = payment.getAmount() != null && Math.abs(payment.getAmount() - refund.getAmount()) < 0.0001;
    if (payment.getProvider() == PaymentGateway.RAZORPAY) {
      return this.prepareRazorpay(payment, refund, full, requestId);
    }
    if (payment.getProvider() == PaymentGateway.WALLET) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null, null);
    }
    if (payment.getProvider() != PaymentGateway.VNPAY) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null,
          "Refund is not supported for provider " + payment.getProvider() + ": refund manually");
    }
    if (!this.vnpayRefundEnabled) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null,
          "Automatic VNPay refunds are turned off: refund manually");
    }
    final String orderInfo = "Refund booking " + refund.getBookingId();
    final VNPayRefundService.Command command = new VNPayRefundService.Command(payment.getId().toString(),
        refund.getAmount(), full, payment.getTransactionId(), this.originalTransactionDate(payment), orderInfo,
        requestedBy == null || requestedBy.isBlank() ? "airline-system" : requestedBy, requestId);
    return new Prepared(payment.getId(), payment.getProvider(), command, null, null);
  }

  /**
   * Razorpay đã thu INR (số đã quy đổi lúc tạo link), nên hoàn theo TỶ LỆ trên số INR đã thu chứ không quy đổi lại theo
   * tỷ giá hôm nay: hoàn toàn bộ trả đúng số INR đã thu, hoàn một phần trả {@code đã thu × (VND hoàn / VND đã trả)}.
   * Như vậy trượt tỷ giá không làm khách nhận nhiều hơn hoặc ít hơn phần tương ứng của mình.
   */
  private Prepared prepareRazorpay(final Payment payment, final Refund refund, final boolean full,
      final String requestId) {
    if (!this.razorpayRefundEnabled) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null,
          "Automatic Razorpay refunds are turned off: refund manually");
    }
    if (payment.getChargeAmountMinor() == null || payment.getAmount() == null || payment.getAmount() <= 0) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null,
          "The payment has no recorded Razorpay charge amount (created before currency conversion): refund manually");
    }
    final long charged = payment.getChargeAmountMinor();
    final long minor = full ? charged : Math.min(charged, java.math.BigDecimal.valueOf(charged)
        .multiply(java.math.BigDecimal.valueOf(refund.getAmount()))
        .divide(java.math.BigDecimal.valueOf(payment.getAmount()), 0, java.math.RoundingMode.HALF_UP).longValue());
    if (minor <= 0) {
      return new Prepared(payment.getId(), payment.getProvider(), null, null,
          "The refund is too small to be expressed in the Razorpay currency: refund manually");
    }
    final String razorpayPaymentId = payment.getTransactionId() != null && !payment.getTransactionId().isBlank()
        ? payment.getTransactionId() : payment.getProviderPaymentId();
    return new Prepared(payment.getId(), payment.getProvider(), null,
        new RazorpayRefundService.Command(razorpayPaymentId, minor, requestId), null);
  }

  private static RefundSucceededEvent succeeded(final Refund refund) {
    return new RefundSucceededEvent(refund.getId(), refund.getPaymentId(), refund.getBookingId(), refund.getAmount());
  }

  private RefundResponse record(final UUID refundId, final UUID paymentId, final VNPayRefundService.Result result) {
    final Refund refund = this.refundRepository.findById(refundId).orElseThrow();
    switch (result.outcome()) {
      case SUCCESS -> {
        refund.setStatus(RefundStatus.SUCCESS);
        refund.setProviderTransactionNo(result.transactionNo());
        refund.setFailureReason(null);
        refund.setOutcomeUnknown(false);
        final Payment payment = this.paymentRepository.findById(paymentId).orElseThrow();
        markPaymentRefunded(payment, result.transactionNo());
        this.creditWallet(payment, refund);
        this.paymentRepository.save(payment);
        log.info("Refund {} succeeded for booking {} (provider transaction {})", refundId, refund.getBookingId(),
            result.transactionNo());
        this.events.publishEvent(succeeded(refund));
      }
      case REJECTED -> {
        refund.setStatus(RefundStatus.FAILED);
        refund.setOutcomeUnknown(false);
        refund.setFailureReason(truncate("Rejected" + codeOf(result) + ": " + result.message()));
        log.warn("Refund {} rejected for booking {}: {}", refundId, refund.getBookingId(), result.message());
      }
      case UNKNOWN -> {
        refund.setStatus(RefundStatus.FAILED);
        refund.setOutcomeUnknown(true);
        refund.setFailureReason(truncate("UNKNOWN OUTCOME, verify in the gateway's merchant portal before retrying: "
            + result.message()));
        log.error("Refund {} has an UNKNOWN outcome for booking {}: {}", refundId, refund.getBookingId(),
            result.message());
      }
    }
    return toResponse(this.refundRepository.save(refund));
  }

  private RefundResponse current(final UUID refundId) {
    return this.transactionTemplate.execute(status -> toResponse(this.refundRepository.findById(refundId)
        .orElseThrow(() -> new ResourceNotFoundException("Refund", "id", refundId))));
  }

  /** vnp_CreateDate của giao dịch gốc; payment cũ (trước khi lưu cột này) suy ra từ createdAt, có thể lệch vài giây. */
  private String originalTransactionDate(final Payment payment) {
    if (payment.getProviderCreateDate() != null && !payment.getProviderCreateDate().isBlank()) {
      return payment.getProviderCreateDate();
    }
    log.warn("Payment {} has no stored VNPay create date; deriving it from createdAt (the gateway may reject it)",
        payment.getId());
    return VNP_DATE.format(payment.getCreatedAt().atZone(VIETNAM));
  }

  /**
   * Payment DUPLICATE giữ nguyên trạng thái sau khi hoàn: mọi chỗ tìm "payment đã trả tiền của booking" (SUCCESS/REFUNDED)
   * phải luôn ra payment thật, không phải bản trùng. Đã hoàn hay chưa xem ở {@code refundId}.
   */
  private void creditWallet(final Payment payment, final Refund refund) {
    if (payment.getProvider() == PaymentGateway.WALLET) {
      this.walletService.credit(payment.getUserId(), refund.getAmount(), refund.getId(), refund.getBookingId());
    }
  }

  private static void markPaymentRefunded(final Payment payment, final String providerTransactionNo) {
    if (payment.getStatus() != PaymentStatus.DUPLICATE) {
      payment.setStatus(PaymentStatus.REFUNDED);
    }
    payment.setRefundId(providerTransactionNo);
  }

  private static String codeOf(final VNPayRefundService.Result result) {
    return result.responseCode() == null ? "" : " (" + result.responseCode() + ")";
  }

  private static String truncate(final String value) {
    return value != null && value.length() > 500 ? value.substring(0, 500) : value;
  }

  static RefundResponse toResponse(final Refund refund) {
    return RefundResponse.builder().refundId(refund.getId()).paymentId(refund.getPaymentId())
        .bookingId(refund.getBookingId()).amount(refund.getAmount()).status(refund.getStatus())
        .failureReason(refund.getFailureReason()).providerTransactionNo(refund.getProviderTransactionNo()).build();
  }
}
