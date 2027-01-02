package com.nitditto.service.impl;

import com.nitditto.client.UserClient;
import com.nitditto.enums.PaymentGateway;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.payload.response.PaymentGatewayResponse;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.event.PaymentFailedEvent;
import com.nitditto.event.PaymentSucceededEvent;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.PaymentMapper;
import com.nitditto.model.Payment;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.request.PaymentVerifyRequest;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.payload.response.PaymentLinkResponse;
import com.nitditto.repository.PaymentRepository;
import com.nitditto.repository.spec.PaymentSpecs;
import com.nitditto.service.AdminPaymentFilter;
import com.nitditto.service.PaymentRecordService;
import com.nitditto.service.PaymentService;
import com.nitditto.service.WalletService;
import com.nitditto.service.gateway.ExchangeRateService;
import com.nitditto.service.gateway.ClientIpPolicy;
import com.nitditto.service.gateway.RazorpayService;
import com.nitditto.service.gateway.VNPayQueryService;
import com.nitditto.service.gateway.VNPayService;
import com.nitditto.service.gateway.VnpayIpnResponse;
import com.razorpay.RazorpayException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final RazorpayService razorpayService;
    private final VNPayService vnPayService;
    private final ApplicationEventPublisher eventPublisher;
    private final UserClient userClient;
    private final Clock clock;
    private final PaymentRecordService paymentRecordService;
    private final ClientIpPolicy clientIpPolicy;
    private final ExchangeRateService exchangeRateService;
    private final WalletService walletService;
    // Transaction ngắn trong method điều phối không chạy trong transaction (gọi @Transactional trong cùng class thì
    // không qua proxy).
    private final TransactionOperations transactionOperations;

    // Chỉ trả lại link cũ khi khách còn dư thời gian để dùng nó (còn ít nhất chừng này trước hạn thật của link).
    private static final Duration REUSE_MARGIN = Duration.ofMinutes(1);
    // Payment tạo trước khi lưu hạn link: link VNPay cũ sống 15 phút từ lúc tạo.
    private static final Duration LEGACY_REUSE_WINDOW = Duration.ofMinutes(10);
    // Quá hạn link chừng này mà VNPay vẫn chưa có giao dịch hoàn tất thì coi là thất bại (chờ kết quả về muộn).
    private static final Duration RECONCILE_GRACE = Duration.ofMinutes(15);
    // Payment cũ chưa lưu hạn link (link VNPay cũ sống 15 phút) + thời gian chờ như trên.
    private static final Duration RECONCILE_GIVE_UP = Duration.ofMinutes(30);

    @Override
    public List<PaymentGatewayResponse> getAvailableGateways() {
        return List.of(
                PaymentGatewayResponse.builder().code(PaymentGateway.WALLET).name("Wallet").enabled(true).build(),
                PaymentGatewayResponse.builder().code(PaymentGateway.RAZORPAY).name("Razorpay")
                        .enabled(this.razorpayService.isConfigured()).build(),
                PaymentGatewayResponse.builder().code(PaymentGateway.VNPAY).name("VNPay")
                        .enabled(this.vnPayService.isConfigured()).build());
    }

    // KHÔNG chạy trong transaction DB (repository-transactions.md, feign-client.md): có gọi user-service và cổng thanh toán. Các bước ghi DB là
    // những transaction ngắn riêng ở PaymentRecordService, commit trước khi gọi mạng.
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentInitiateResponse initiatePayment(final PaymentInitiateRequest request, final String clientIp) {
        log.info("Initiating payment for bookingId={}, userId={}, gateway={}", request.getBookingId(), request.getUserId(), request.getPaymentGateway());
        if (!this.paymentRepository.findByBookingIdAndStatusIn(request.getBookingId(),
                List.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED)).isEmpty()) {
            throw new BusinessException("Booking already has a successful payment: " + request.getBookingId());
        }
        final PaymentInitiateResponse reused = this.reusablePendingPayment(request);
        if (reused != null) {
            return reused;
        }

        final PaymentGateway gateway = request.getPaymentGateway();
        if (gateway != PaymentGateway.VNPAY && gateway != PaymentGateway.RAZORPAY && gateway != PaymentGateway.WALLET) {
            throw new BusinessException("Payment gateway not supported yet: " + gateway);
        }
        // Báo thiếu tiền ngay; việc trừ thật (và kiểm lại) nằm ở verify.
        if (gateway == PaymentGateway.WALLET
                && this.walletService.balanceOf(request.getUserId()) < request.getAmount()) {
            throw new BusinessException("Insufficient wallet balance");
        }
        // Bước 1 (mạng, không transaction): dữ liệu người dùng cho Razorpay, lấy TRƯỚC khi ghi bất cứ thứ gì.
        final UserDTO user = gateway == PaymentGateway.RAZORPAY ? this.fetchUser(request.getUserId()) : null;

        // Quy đổi sang loại tiền cổng thu (Razorpay: VND -> INR) trước khi ghi gì: không có tỷ giá đáng tin thì từ chối.
        final ExchangeRateService.Quote quote = gateway == PaymentGateway.RAZORPAY
                ? this.exchangeRateService.quoteFromVnd("INR", request.getAmount()) : null;

        // Bước 2: ghi payment PENDING, commit ngay (transaction ngắn).
        final Payment payment = this.paymentRecordService.createPending(request, quote);

        // Bước 3 (mạng, không transaction): tạo link ở cổng.
        final PaymentLinkResponse paymentLink;
        try {
            paymentLink = switch (gateway) {
                case WALLET -> walletLink(payment, request.getExpiresAt());
                case VNPAY -> this.vnPayService.createPaymentLink(payment, this.clientIpPolicy.resolve(clientIp),
                        request.getExpiresAt());
                default -> this.razorpayService.createPaymentLink(user, payment, request.getExpiresAt());
            };
        } catch (final RazorpayException ex) {
            log.error("Razorpay createPaymentLink failed for paymentId={}", payment.getId(), ex);
            this.paymentRecordService.markLinkCreationFailed(payment.getId(), "Could not create payment link");
            throw new BusinessException("Failed to create payment link: " + ex.getMessage());
        } catch (final RuntimeException ex) {
            this.paymentRecordService.markLinkCreationFailed(payment.getId(), "Could not create payment link");
            throw ex;
        }

        // Bước 4: gắn link vào payment (transaction ngắn thứ hai).
        this.paymentRecordService.attachLink(payment.getId(), paymentLink);

        return withCharge(PaymentInitiateResponse.builder()
                .paymentId(payment.getId())
                .paymentGateway(request.getPaymentGateway())
                .amount(request.getAmount())
                .description(request.getDescription())
                .providerReferenceId(paymentLink.getPaymentLinkId())
                .checkoutUrl(paymentLink.getPaymentLinkUrl())
                .success(true)
                .message("Payment initiated successfully")
                .expiresAt(paymentLink.getExpiresAt()), payment).build();
    }

    // Ví không có cổng ngoài: "link" là trang kết quả của app, trang đó gọi verify để trừ tiền.
    private static PaymentLinkResponse walletLink(final Payment payment, final Instant expiresAt) {
        return PaymentLinkResponse.builder()
                .paymentLinkId("WALLET-" + payment.getId())
                .paymentLinkUrl("/payment/result?gateway=WALLET&paymentId=" + payment.getId())
                .expiresAt(expiresAt)
                .build();
    }

    // Cổng thu loại tiền khác VND: cho giao diện biết khách thật sự trả bao nhiêu và theo tỷ giá nào.
    private static PaymentInitiateResponse.PaymentInitiateResponseBuilder withCharge(
            final PaymentInitiateResponse.PaymentInitiateResponseBuilder builder, final Payment payment) {
        if (payment.getChargeAmountMinor() != null) {
            builder.chargeCurrency(payment.getChargeCurrency()).chargeAmount(payment.getChargeAmountMinor() / 100.0)
                    .exchangeRate(payment.getFxRate()).exchangeRateMarginPercent(payment.getFxMarginPercent())
                    .exchangeRateSource(payment.getFxSource());
        }
        return builder;
    }

    private UserDTO fetchUser(final UUID userId) {
        final var response = this.userClient.getUserById(userId);
        final UserDTO user = response == null || response.getBody() == null ? null : response.getBody().getData();
        if (user == null) {
            throw new BusinessException("Could not load the paying user: " + userId);
        }
        return user;
    }

    /**
     * `initiate` gọi lặp (bấm đúp, retry, nhiều tab) cho cùng booking: trả lại link còn hạn thay vì tạo thêm payment, để
     * khách không có hai link cùng trả được. Chỉ tái dùng khi cùng người, cùng cổng, cùng số tiền.
     */
    // Link còn dùng được nếu còn ít nhất REUSE_MARGIN trước hạn thật của link; payment cũ chưa lưu hạn thì tính từ lúc tạo.
    private boolean linkStillUsable(final Payment pending) {
        final Instant now = this.clock.instant();
        if (pending.getLinkExpiresAt() != null) {
            return pending.getLinkExpiresAt().minus(REUSE_MARGIN).isAfter(now);
        }
        return pending.getCreatedAt() != null && pending.getCreatedAt().plus(LEGACY_REUSE_WINDOW).isAfter(now);
    }

    private PaymentInitiateResponse reusablePendingPayment(final PaymentInitiateRequest request) {
        final Payment pending = this.paymentRepository.findFirstByBookingIdAndProviderAndStatusOrderByCreatedAtDesc(
                request.getBookingId(), request.getPaymentGateway(), PaymentStatus.PENDING).orElse(null);
        if (pending == null || pending.getCheckoutUrl() == null || pending.getCheckoutUrl().isBlank()
                || !request.getUserId().equals(pending.getUserId())
                || !java.util.Objects.equals(request.getAmount(), pending.getAmount())
                || !this.linkStillUsable(pending)) {
            return null;
        }
        log.info("Reusing pending paymentId={} for bookingId={}", pending.getId(), pending.getBookingId());
        return withCharge(PaymentInitiateResponse.builder()
                .paymentId(pending.getId())
                .paymentGateway(pending.getProvider())
                .amount(pending.getAmount())
                .description(request.getDescription())
                .providerReferenceId(pending.getProviderPaymentId())
                .checkoutUrl(pending.getCheckoutUrl())
                .success(true)
                .message("Existing payment link reused")
                .expiresAt(pending.getLinkExpiresAt()), pending).build();
    }

    /**
     * KHÔNG bọc cả method trong transaction (repository-transactions.md): nhánh Razorpay phải gọi API Razorpay, nếu giữ DB connection
     * suốt lời gọi đó thì Razorpay chậm sẽ làm cạn pool. Gọi mạng trước, rồi ghi DB trong một transaction ngắn
     * (event PaymentSucceeded/Failed vẫn phát trong transaction đó nên listener AFTER_COMMIT chạy như cũ).
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentDTO verifyPayment(final PaymentVerifyRequest request, final UUID callerUserId) {
        if (request.getGateway() == PaymentGateway.WALLET) {
            return this.transactionOperations.execute(status ->
                    this.payFromWallet(request.getWalletPaymentId(), callerUserId));
        }
        if (request.getGateway() == PaymentGateway.VNPAY || (request.getVnpTxnRef() != null && !request.getVnpTxnRef().isBlank())) {
            // VNPay: chữ ký kiểm tại chỗ, không có lời gọi mạng nên chỉ cần một transaction.
            return this.transactionOperations.execute(status -> this.verifyVnpay(request, callerUserId));
        }

        final JSONObject paymentDetails;
        try {
            paymentDetails = this.razorpayService.fetchPaymentDetails(request.getRazorpayPaymentId());
        } catch (RazorpayException ex) {
            log.error("Razorpay fetchPaymentDetails failed for razorpayPaymentId={}", request.getRazorpayPaymentId(), ex);
            throw new BusinessException("Failed to fetch payment details: " + ex.getMessage());
        }
        return this.transactionOperations.execute(status ->
                this.applyRazorpayDetails(request, paymentDetails, callerUserId));
    }

    private PaymentDTO payFromWallet(final UUID paymentId, final UUID callerUserId) {
        if (paymentId == null) {
            throw new BusinessException("Missing wallet payment id");
        }
        final Payment payment = this.paymentRepository.findForUpdateById(paymentId)
                .filter(found -> found.getProvider() == PaymentGateway.WALLET)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", paymentId));
        this.requireOwner(payment, callerUserId);
        if (isCharged(payment)) {
            return PaymentMapper.toDTO(payment);
        }
        if (payment.getStatus() != PaymentStatus.PENDING || (payment.getLinkExpiresAt() != null
                && !payment.getLinkExpiresAt().isAfter(this.clock.instant()))) {
            throw new BusinessException("The payment window has expired");
        }
        this.walletService.debit(callerUserId, payment.getAmount(), payment.getId(), payment.getBookingId());
        this.markSuccess(payment, "WALLET-" + payment.getId());
        // Cổng ngoài thì tiền đã mất nên ghi DUPLICATE; ví thì ném lỗi để rollback luôn lần trừ.
        if (payment.getStatus() == PaymentStatus.DUPLICATE) {
            throw new BusinessException("Booking already has a successful payment");
        }
        return PaymentMapper.toDTO(this.paymentRepository.save(payment));
    }

    private PaymentDTO verifyVnpay(final PaymentVerifyRequest request, final UUID callerUserId) {
        final Payment payment = this.findByVnpTxnRef(request.getVnpTxnRef());
        this.requireOwner(payment, callerUserId);
        // Không có tham số + chữ ký gốc từ VNPay thì không thể chứng minh khách đã trả tiền.
        if (request.getVnpParams() == null || request.getVnpParams().isEmpty()) {
            throw new BusinessException("Missing VNPay parameters");
        }
        return this.processVnpayResult(payment, request.getVnpParams());
    }

    private PaymentDTO applyRazorpayDetails(final PaymentVerifyRequest request, final JSONObject paymentDetails,
            final UUID callerUserId) {
        final JSONObject notes = paymentDetails.optJSONObject("notes");
        final String paymentIdFromNotes = notes == null ? null : notes.optString("payment_id", null);
        if (paymentIdFromNotes == null) {
            throw new BusinessException("Razorpay payment has no linked payment_id in notes");
        }

        final Payment payment = this.paymentRepository.findById(UUID.fromString(paymentIdFromNotes))
                .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", paymentIdFromNotes));
        this.requireOwner(payment, callerUserId);
        if (isCharged(payment)) {
            return PaymentMapper.toDTO(payment);
        }

        final String status = paymentDetails.optString("status");
        payment.setProviderPaymentId(request.getRazorpayPaymentId());

        if ("captured".equalsIgnoreCase(status)) {
            this.requireMatchingRazorpayCharge(payment, paymentDetails);
            this.markSuccess(payment, request.getRazorpayPaymentId());
        } else if ("failed".equalsIgnoreCase(status)) {
            this.markFailed(payment, paymentDetails.optString("error_description", "Payment verification failed"));
            log.warn("Payment {} failed for bookingId={}: {}", payment.getId(), payment.getBookingId(), payment.getFailureReason());
        } else {
            // created/authorized: Razorpay chưa xử lý xong, giữ nguyên PENDING để client retry verify
            log.info("Payment {} still in intermediate Razorpay status={}", payment.getId(), status);
        }

        this.paymentRepository.save(payment);
        return PaymentMapper.toDTO(payment);
    }

    // Số tiền/loại tiền Razorpay đã thu phải khớp số đã quy đổi lúc tạo link. Payment cũ (trước khi lưu số quy đổi) không kiểm tra.
    private void requireMatchingRazorpayCharge(final Payment payment, final JSONObject details) {
        if (payment.getChargeAmountMinor() == null) {
            return;
        }
        final long amount = details.optLong("amount", -1);
        final String currency = details.optString("currency", "");
        if (amount != payment.getChargeAmountMinor() || !currency.equalsIgnoreCase(payment.getChargeCurrency())) {
            log.error("Razorpay charge {} {} does not match payment {} ({} {})", amount, currency, payment.getId(),
                    payment.getChargeAmountMinor(), payment.getChargeCurrency());
            throw new BusinessException("Razorpay amount does not match the payment");
        }
    }

    // verify do khách tự gọi qua gateway: chỉ chủ của payment mới được xác nhận, kẻ khác biết mã giao dịch cũng không can thiệp được.
    private void requireOwner(final Payment payment, final UUID callerUserId) {
        if (callerUserId == null || !callerUserId.equals(payment.getUserId())) {
            log.warn("User {} tried to verify payment {} owned by another user", callerUserId, payment.getId());
            throw new ForbiddenException("You are not allowed to verify this payment");
        }
    }

    @Override
    public Page<PaymentDTO> searchForAdmin(final AdminPaymentFilter filter, final Pageable pageable) {
        return this.paymentRepository.findAll(Specification.where(PaymentSpecs.status(filter.status()))
                .and(PaymentSpecs.provider(filter.provider()))
                .and(PaymentSpecs.bookingId(filter.bookingId()))
                .and(PaymentSpecs.refunded(filter.refunded()))
                .and(PaymentSpecs.createdFrom(filter.from()))
                .and(PaymentSpecs.createdBefore(filter.to())), pageable).map(PaymentMapper::toDTO);
    }

    @Override
    public Page<PaymentDTO> getAllPayments(final UUID userId, final Pageable pageable) {
        return this.paymentRepository.findByUserId(userId, pageable).map(PaymentMapper::toDTO);
    }

    @Override
    public Map<UUID, PaymentDTO> getPaymentsByBookingIds(final List<UUID> bookingIds) {
        if (bookingIds == null || bookingIds.isEmpty()) {
            return Collections.emptyMap();
        }
        // Một booking có thể có nhiều lần thanh toán (thử lại): payment SUCCESS thắng, còn lại lấy bản ghi mới nhất.
        return this.paymentRepository.findByBookingIdIn(bookingIds).stream()
                .collect(Collectors.toMap(
                        Payment::getBookingId,
                        PaymentMapper::toDTO,
                        PaymentServiceImpl::preferSuccessful));
    }

    private static PaymentDTO preferSuccessful(final PaymentDTO existing, final PaymentDTO replacement) {
        if (existing.getPaymentStatus() == PaymentStatus.SUCCESS) {
            return existing;
        }
        return replacement;
    }

    @Override
    @Transactional
    public PaymentDTO checkPaymentVNPay(final Map<String, String> params) {
        log.info("Checking VNPay payment status for params keys: {}", params == null ? null : params.keySet());
        if (params == null || params.isEmpty()) {
            throw new BusinessException("Missing query parameters for VNPay check");
        }

        // Endpoint công khai nên CHỈ phục vụ kết quả có chữ ký của VNPay: không có kết quả/chữ ký thì không tra cứu
        // (trước đây hỏi theo paymentId/bookingId trả về cả PaymentDTO cho bất kỳ ai). Kiểm tra chữ ký TRƯỚC khi chạm DB
        // để không dò được payment nào tồn tại qua mã lỗi 404 so với 400.
        final String responseCode = params.get("vnp_ResponseCode");
        final String secureHash = params.get("vnp_SecureHash");
        if (responseCode == null || responseCode.isBlank() || secureHash == null || secureHash.isBlank()) {
            throw new BusinessException("VNPay result parameters are required");
        }
        if (!this.vnPayService.verifySignature(onlyVnpFields(params), secureHash)) {
            throw new BusinessException("Invalid VNPay signature");
        }

        final Payment payment = this.findByVnpTxnRef(params.get("vnp_TxnRef"));
        return this.processVnpayResult(payment, params);
    }

    /**
     * Xử lý kết quả VNPay trả về. BẮT BUỘC chữ ký hợp lệ: trước đây thiếu vnp_SecureHash thì bỏ qua bước kiểm tra, nghĩa
     * là ai cũng có thể tự gọi endpoint với vnp_ResponseCode=00 để đánh dấu payment (và nay là cả booking) đã thanh toán.
     */
    private PaymentDTO processVnpayResult(final Payment payment, final Map<String, String> params) {
        final Map<String, String> vnpFields = onlyVnpFields(params);
        if (!this.vnPayService.verifySignature(vnpFields, vnpFields.get("vnp_SecureHash"))) {
            throw new BusinessException("Invalid VNPay signature");
        }
        if (!payment.getId().toString().equals(vnpFields.get("vnp_TxnRef"))) {
            throw new BusinessException("VNPay reference does not match the payment");
        }
        this.requireMatchingAmount(payment, vnpFields.get("vnp_Amount"));

        if (isCharged(payment)) {
            return PaymentMapper.toDTO(payment);
        }

        this.applyVnpayResult(payment, vnpFields);
        return PaymentMapper.toDTO(payment);
    }

    // Ghi kết quả VNPay (đã kiểm chữ ký, tham chiếu và số tiền) vào payment: dùng chung cho trình duyệt quay lại và IPN.
    private void applyVnpayResult(final Payment payment, final Map<String, String> vnpFields) {
        final String responseCode = vnpFields.get("vnp_ResponseCode");
        final String transactionNo = vnpFields.get("vnp_TransactionNo");
        if (transactionNo != null && !transactionNo.isBlank()) {
            payment.setProviderPaymentId(transactionNo);
        }
        if ("00".equals(responseCode)) {
            this.markSuccess(payment, transactionNo);
        } else {
            this.markFailed(payment, getVNPayErrorMessage(responseCode));
            log.warn("VNPay: Payment {} is FAILED with code: {}", payment.getId(), responseCode);
        }
        this.paymentRepository.save(payment);
    }

    @Override
    @Transactional
    public VnpayIpnResponse handleVnpayIpn(final Map<String, String> params) {
        final Map<String, String> vnpFields = params == null ? Map.of() : onlyVnpFields(params);
        // Chữ ký TRƯỚC khi chạm DB: không dò được payment nào tồn tại qua mã trả về.
        if (!this.vnPayService.verifySignature(vnpFields, vnpFields.get("vnp_SecureHash"))) {
            log.warn("VNPay IPN rejected: invalid signature (txnRef={})", vnpFields.get("vnp_TxnRef"));
            return VnpayIpnResponse.INVALID_SIGNATURE;
        }
        final Payment payment = this.findPaymentByTxnRefOrNull(vnpFields.get("vnp_TxnRef"));
        if (payment == null) {
            log.warn("VNPay IPN: no payment for txnRef={}", vnpFields.get("vnp_TxnRef"));
            return VnpayIpnResponse.ORDER_NOT_FOUND;
        }
        if (!this.amountMatches(payment, vnpFields.get("vnp_Amount"))) {
            log.error("VNPay IPN: amount mismatch for payment {} (vnp_Amount={})", payment.getId(),
                    vnpFields.get("vnp_Amount"));
            return VnpayIpnResponse.INVALID_AMOUNT;
        }
        final boolean succeeded = "00".equals(vnpFields.get("vnp_ResponseCode"));
        // Đã chốt: SUCCESS/REFUNDED/DUPLICATE không bao giờ đổi; FAILED chỉ được đổi nếu VNPay báo thành công muộn.
        final PaymentStatus status = payment.getStatus();
        if (isCharged(payment) || (status == PaymentStatus.FAILED && !succeeded)) {
            return VnpayIpnResponse.ALREADY_CONFIRMED;
        }
        this.applyVnpayResult(payment, vnpFields);
        log.info("VNPay IPN applied to payment {} (bookingId={}, vnp_ResponseCode={})", payment.getId(),
                payment.getBookingId(), vnpFields.get("vnp_ResponseCode"));
        return VnpayIpnResponse.CONFIRMED;
    }

    @Override
    @Transactional
    public void applyVnpayQuery(final UUID paymentId, final VNPayQueryService.Result result) {
        final Payment payment = this.paymentRepository.findById(paymentId).orElse(null);
        if (payment == null || payment.getStatus() != PaymentStatus.PENDING) {
            return; // IPN hoặc trình duyệt đã chốt trong lúc chờ tra cứu
        }
        payment.setLastReconciledAt(this.clock.instant());
        switch (result.outcome()) {
            case PAID -> this.confirmPaidByQuery(payment, result);
            case FAILED -> {
                this.markFailed(payment, "VNPay reports the transaction failed: " + result.message());
                log.warn("Reconcile: payment {} is FAILED at VNPay (status={})", payment.getId(), result.transactionStatus());
            }
            case NOT_FOUND, IN_PROGRESS -> {
                // Link thanh toán đã hết hạn mà VNPay vẫn không có giao dịch hoàn tất: khách sẽ không trả được nữa.
                if (this.giveUpAt(payment) != null && !this.giveUpAt(payment).isAfter(this.clock.instant())) {
                    this.markFailed(payment, "Payment link expired without a completed payment");
                    log.info("Reconcile: payment {} expired unpaid (VNPay outcome={})", payment.getId(), result.outcome());
                }
            }
            case UNKNOWN -> log.warn("Reconcile: payment {} could not be classified (code={}, status={}, message={}); "
                    + "check it in the VNPay merchant portal", payment.getId(), result.responseCode(),
                    result.transactionStatus(), result.message());
        }
        this.paymentRepository.save(payment);
    }

    // Hạn thật của link (nếu biết) cộng thời gian chờ kết quả muộn; payment cũ tính từ lúc tạo.
    private Instant giveUpAt(final Payment payment) {
        if (payment.getLinkExpiresAt() != null) {
            return payment.getLinkExpiresAt().plus(RECONCILE_GRACE);
        }
        return payment.getCreatedAt() == null ? null : payment.getCreatedAt().plus(RECONCILE_GIVE_UP);
    }

    private void confirmPaidByQuery(final Payment payment, final VNPayQueryService.Result result) {
        if (!this.amountMatches(payment, result.amount())) {
            log.error("Reconcile: VNPay says payment {} is paid but vnp_Amount={} does not match; NOT confirming, check manually",
                    payment.getId(), result.amount());
            return;
        }
        if (result.transactionNo() != null && !result.transactionNo().isBlank()) {
            payment.setProviderPaymentId(result.transactionNo());
        }
        log.warn("Reconcile: payment {} was paid at VNPay but never reported back; confirming it now", payment.getId());
        this.markSuccess(payment, result.transactionNo());
    }

    private Payment findPaymentByTxnRefOrNull(final String txnRef) {
        try {
            return this.paymentRepository.findById(UUID.fromString(txnRef)).orElse(null);
        } catch (final IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }

    private boolean amountMatches(final Payment payment, final String vnpAmount) {
        if (vnpAmount == null || payment.getAmount() == null) {
            return false;
        }
        try {
            final BigDecimal expected = BigDecimal.valueOf(payment.getAmount()).multiply(BigDecimal.valueOf(100));
            return expected.compareTo(new BigDecimal(vnpAmount)) == 0;
        } catch (final NumberFormatException ex) {
            return false;
        }
    }

    private void requireMatchingAmount(final Payment payment, final String vnpAmount) {
        if (vnpAmount == null || payment.getAmount() == null) {
            return;
        }
        final BigDecimal expected = BigDecimal.valueOf(payment.getAmount()).multiply(BigDecimal.valueOf(100));
        if (expected.compareTo(new BigDecimal(vnpAmount)) != 0) {
            throw new BusinessException("VNPay amount does not match the payment amount");
        }
    }

    // Tiền đã bị thu (kể cả đã hoàn hoặc thu trùng): callback gọi lại không được đổi trạng thái, mã giao dịch hay phát event.
    private static boolean isCharged(final Payment payment) {
        final PaymentStatus status = payment.getStatus();
        return status == PaymentStatus.SUCCESS || status == PaymentStatus.REFUNDED || status == PaymentStatus.DUPLICATE;
    }

    // Chuyển sang SUCCESS; sau commit PaymentOutcomePublisher báo booking (Kafka rồi HTTP); gọi lặp lại (đã SUCCESS) thì không báo thêm.
    private void markSuccess(final Payment payment, final String transactionId) {
        if (isCharged(payment)) {
            return;
        }
        final Payment alreadyPaid = this.paymentRepository.findByBookingIdAndStatusIn(payment.getBookingId(),
                List.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED)).stream()
                .filter(other -> !other.getId().equals(payment.getId())).findFirst().orElse(null);
        if (alreadyPaid != null) {
            // Khách trả lần hai cho booking đã thanh toán (hai link, hai tab...). Tiền ĐÃ bị thu nhưng đây không được là payment
            // thành công thứ hai: booking/hoàn tiền giả định một payment trả tiền cho mỗi booking. Không phát event, chờ hoàn tay.
            payment.setStatus(PaymentStatus.DUPLICATE);
            payment.setTransactionId(transactionId);
            payment.setPaidAt(LocalDateTime.now());
            payment.setFailureReason("DUPLICATE PAYMENT: booking already paid by payment " + alreadyPaid.getId()
                    + "; the customer was charged twice and must be refunded manually");
            log.error("DUPLICATE payment {} for bookingId={}: already paid by {}; refund it manually", payment.getId(),
                    payment.getBookingId(), alreadyPaid.getId());
            return;
        }
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setPaidBookingId(payment.getBookingId());
        if (transactionId != null && !transactionId.isBlank()) {
            payment.setTransactionId(transactionId);
        }
        payment.setPaidAt(LocalDateTime.now());
        log.info("Payment {} captured successfully for bookingId={}", payment.getId(), payment.getBookingId());
        this.eventPublisher.publishEvent(new PaymentSucceededEvent(payment.getId(), payment.getBookingId(),
                payment.getUserId(), payment.getAmount(), payment.getTransactionId(), payment.getProviderPaymentId(),
                payment.getPaidAt()));
    }

    // Chuyển sang FAILED và phát PaymentFailedEvent (đẩy lên Kafka SAU KHI commit). Không ai nhả ghế ở đây: booking-service
    // là bên duy nhất chốt/nhả ghế, ghế đang giữ tự hết hạn theo TTL.
    // Gọi lặp lại khi đã FAILED thì không phát thêm.
    private void markFailed(final Payment payment, final String reason) {
        if (payment.getStatus() == PaymentStatus.FAILED || isCharged(payment)) {
            return;
        }
        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(reason);
        this.eventPublisher.publishEvent(new PaymentFailedEvent(payment.getId(), payment.getBookingId(),
                payment.getUserId(), payment.getAmount(), payment.getTransactionId(), reason));
    }

    private Payment findByVnpTxnRef(final String txnRef) {
        try {
            return this.paymentRepository.findById(UUID.fromString(txnRef))
                    .orElseThrow(() -> new ResourceNotFoundException("Payment", "id", txnRef));
        } catch (final IllegalArgumentException | NullPointerException ex) {
            throw new BusinessException("Invalid VNPay transaction reference");
        }
    }

    // Chữ ký VNPay chỉ tính trên các field vnp_*; field khác (paymentId, bookingId...) không được đưa vào.
    private static Map<String, String> onlyVnpFields(final Map<String, String> params) {
        final Map<String, String> fields = new HashMap<>();
        params.forEach((key, value) -> {
            if (key != null && key.startsWith("vnp_")) {
                fields.put(key, value);
            }
        });
        return fields;
    }

    private String getVNPayErrorMessage(final String code) {
        return switch (code) {
            case "00" -> "Transaction successful";
            case "07" -> "Suspected fraudulent transaction";
            case "09" -> "Customer card/account not registered for Internet Banking";
            case "10" -> "Customer authentication failed more than 3 times";
            case "11" -> "Payment session timed out";
            case "12" -> "Customer card/account is locked";
            case "24" -> "Transaction cancelled by customer";
            case "51" -> "Insufficient account balance";
            case "65" -> "Daily transaction limit exceeded";
            case "75" -> "Bank system under maintenance";
            default -> "VNPay transaction failed with response code: " + code;
        };
    }
}
