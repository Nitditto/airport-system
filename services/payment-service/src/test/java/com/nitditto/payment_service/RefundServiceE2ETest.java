package com.nitditto.payment_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Payment;
import com.nitditto.model.Refund;
import com.nitditto.payload.request.RefundRequest;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.repository.PaymentRepository;
import com.nitditto.repository.RefundRepository;
import com.nitditto.enums.UserRole;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.service.RefundService;
import com.nitditto.service.gateway.VNPayRefundService;
import com.nitditto.service.gateway.VNPayRefundService.Outcome;
import com.nitditto.service.gateway.VNPayRefundService.Result;
import java.nio.ByteBuffer;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Hoàn tiền trên MySQL thật ({@code airline_payment_test}, transaction + unique constraint thật). Chỉ phần HTTP tới VNPay
 * được mock, để kiểm tra: ghi nhận trước khi gọi cổng, idempotent, không hoàn hai lần dù hai request song song, và
 * quy tắc retry khi kết quả không rõ.
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_payment_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "razorpay.api.key=rzp_test_dummy",
    "razorpay.api.secret=dummy",
    "razorpay.refund-enabled=true",
    "vnpay.refund-enabled=true",
    "vnpay.tmn-code=TESTTMN",
    "vnpay.hash-secret=refund-e2e-secret"
})
@AutoConfigureMockMvc
@RecordApplicationEvents
class RefundServiceE2ETest {

  private static final double PAID = 1_150_000.0;
  private static final UUID ACTOR = UUID.randomUUID();

  @Autowired
  private ApplicationEvents applicationEvents;

  @Autowired
  private RefundService refundService;
  @Autowired
  private RefundRepository refundRepository;
  @Autowired
  private PaymentRepository paymentRepository;
  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private JdbcTemplate jdbcTemplate;
  @MockitoBean
  private VNPayRefundService vnPayRefundService;
  @MockitoBean
  private com.nitditto.service.gateway.RazorpayRefundService razorpayRefundService;

  @BeforeEach
  void clean() {
    this.refundRepository.deleteAll();
    this.paymentRepository.deleteAll();
    reset(this.vnPayRefundService, this.razorpayRefundService);
  }

  @AfterEach
  void cleanAfter() {
    this.refundRepository.deleteAll();
    this.paymentRepository.deleteAll();
  }

  @Test
  void success_recordsTheRefund_marksThePaymentRefunded_andSendsTheOriginalTransactionData() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("99887766"));

    final RefundResponse response = this.refundService.requestRefund(request(payment, 1_050_000.0));

    assertThat(response.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    assertThat(response.getProviderTransactionNo()).isEqualTo("99887766");
    final Refund stored = this.refundRepository.findByPaymentId(payment.getId()).orElseThrow();
    assertThat(stored.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    assertThat(stored.getAmount()).isEqualTo(1_050_000.0);
    assertThat(stored.getAttempts()).isEqualTo(1);
    final Payment after = this.paymentRepository.findById(payment.getId()).orElseThrow();
    assertThat(after.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    assertThat(after.getRefundId()).isEqualTo("99887766");

    final ArgumentCaptor<VNPayRefundService.Command> sent = ArgumentCaptor.forClass(VNPayRefundService.Command.class);
    verify(this.vnPayRefundService).refund(sent.capture());
    assertThat(sent.getValue().txnRef()).isEqualTo(payment.getId().toString());
    assertThat(sent.getValue().amount()).isEqualTo(1_050_000.0);
    assertThat(sent.getValue().fullRefund()).isFalse();
    assertThat(sent.getValue().transactionNo()).isEqualTo("14123456");
    assertThat(sent.getValue().transactionDate()).isEqualTo("20261120100000");
    assertThat(sent.getValue().requestId()).hasSize(32).isEqualTo(stored.getRequestId());
  }

  @Test
  void refundingTheWholeAmount_isSentAsAFullRefund() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("1"));

    this.refundService.requestRefund(request(payment, PAID));

    final ArgumentCaptor<VNPayRefundService.Command> sent = ArgumentCaptor.forClass(VNPayRefundService.Command.class);
    verify(this.vnPayRefundService).refund(sent.capture());
    assertThat(sent.getValue().fullRefund()).isTrue();
  }

  @Test
  void repeatingTheSameRequest_returnsTheExistingRefund_andNeverCallsTheGatewayAgain() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("99887766"));
    final RefundResponse first = this.refundService.requestRefund(request(payment, 1_050_000.0));

    final RefundResponse second = this.refundService.requestRefund(request(payment, 1_050_000.0));

    assertThat(second.getRefundId()).isEqualTo(first.getRefundId());
    assertThat(second.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    verify(this.vnPayRefundService, times(1)).refund(any());
    assertThat(this.refundRepository.count()).isEqualTo(1);
  }

  @Test
  void aDifferentAmountForAnExistingRefund_isRejected() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("1"));
    this.refundService.requestRefund(request(payment, 1_050_000.0));

    assertThatThrownBy(() -> this.refundService.requestRefund(request(payment, 500_000.0)))
        .isInstanceOf(BusinessException.class).hasMessageContaining("different amount");
    verify(this.vnPayRefundService, times(1)).refund(any());
  }

  @Test
  void anAmountAbovePaid_isRejected_andNothingIsRecorded() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);

    assertThatThrownBy(() -> this.refundService.requestRefund(request(payment, PAID + 1)))
        .isInstanceOf(BusinessException.class).hasMessageContaining("exceeds");

    assertThat(this.refundRepository.count()).isZero();
    verify(this.vnPayRefundService, never()).refund(any());
  }

  @Test
  void aBookingWithoutASuccessfulPayment_cannotBeRefunded() {
    final Payment pending = this.paymentRepository.save(Payment.builder().userId(UUID.randomUUID())
        .bookingId(UUID.randomUUID()).amount(PAID).provider(PaymentGateway.VNPAY).status(PaymentStatus.PENDING)
        .build());

    assertThatThrownBy(() -> this.refundService.requestRefund(request(pending, 1000.0)))
        .isInstanceOf(BusinessException.class).hasMessageContaining("no successful payment");
  }

  @Test
  void aRejectedRefund_staysFailed_theCustomerIsNotMarkedRefunded_andCanBeRetriedFreely() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any()))
        .thenReturn(new Result(Outcome.REJECTED, "91", "Transaction not found", null)).thenReturn(ok("777"));

    final RefundResponse failed = this.refundService.requestRefund(request(payment, 1_050_000.0));

    assertThat(failed.getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(failed.getFailureReason()).contains("91").contains("Transaction not found");
    assertThat(this.paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.SUCCESS);
    final String firstRequestId = this.refundRepository.findByPaymentId(payment.getId()).orElseThrow().getRequestId();

    // REJECTED = chắc chắn chưa hoàn: retry không cần xác nhận
    final RefundResponse retried = this.refundService.retry(failed.getRefundId(), false, ACTOR);

    assertThat(retried.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    final Refund stored = this.refundRepository.findById(failed.getRefundId()).orElseThrow();
    assertThat(stored.getAttempts()).isEqualTo(2);
    assertThat(stored.getRequestId()).isNotEqualTo(firstRequestId); // mỗi lần gọi một vnp_RequestId mới
    assertThat(this.paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.REFUNDED);
  }

  @Test
  void anUnknownOutcome_cannotBeRetriedWithoutAnExplicitConfirmation() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any()))
        .thenReturn(new Result(Outcome.UNKNOWN, null, "Could not complete the VNPay call: ResourceAccessException", null))
        .thenReturn(ok("888"));
    final RefundResponse unknown = this.refundService.requestRefund(request(payment, 1_050_000.0));
    assertThat(unknown.getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(unknown.getFailureReason()).startsWith("UNKNOWN OUTCOME");
    assertThat(this.refundRepository.findById(unknown.getRefundId()).orElseThrow().isOutcomeUnknown()).isTrue();

    assertThatThrownBy(() -> this.refundService.retry(unknown.getRefundId(), false, ACTOR))
        .isInstanceOf(BusinessException.class).hasMessageContaining("confirmNotRefunded=true");
    verify(this.vnPayRefundService, times(1)).refund(any()); // chưa gọi cổng lần hai

    final RefundResponse confirmed = this.refundService.retry(unknown.getRefundId(), true, ACTOR);

    assertThat(confirmed.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    verify(this.vnPayRefundService, times(2)).refund(any());
  }

  @Test
  void aSuccessfulRefundCannotBeRetried_itJustReturnsTheResult() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("1"));
    final RefundResponse done = this.refundService.requestRefund(request(payment, 1000.0));

    final RefundResponse again = this.refundService.retry(done.getRefundId(), true, ACTOR);

    assertThat(again.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    verify(this.vnPayRefundService, times(1)).refund(any());
  }

  @Test
  void aRazorpayPaymentWithoutARecordedChargeAmount_isRecordedAsFailed_forManualRefund() {
    final Payment payment = this.paidPayment(PaymentGateway.RAZORPAY); // tạo trước khi có quy đổi tiền tệ

    final RefundResponse response = this.refundService.requestRefund(request(payment, 1000.0));

    assertThat(response.getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(response.getFailureReason()).contains("no recorded Razorpay charge amount").contains("refund manually");
    verify(this.vnPayRefundService, never()).refund(any());
    verify(this.razorpayRefundService, never()).refund(any());
  }

  @Test
  void razorpayRefundsTurnedOff_areLeftForManualRefund_withoutCallingRazorpay() {
    final Payment payment = this.paidRazorpayPayment(419_233L);
    ReflectionTestUtils.setField(this.refundService, "razorpayRefundEnabled", false);
    try {
      final RefundResponse response = this.refundService.requestRefund(request(payment, 1000.0));

      assertThat(response.getStatus()).isEqualTo(RefundStatus.FAILED);
      assertThat(response.getFailureReason()).contains("turned off").contains("refund manually");
      verify(this.razorpayRefundService, never()).refund(any());
    } finally {
      ReflectionTestUtils.setField(this.refundService, "razorpayRefundEnabled", true);
    }
  }

  @Test
  void vnpayRefundsTurnedOff_areLeftForManualRefund_andCanBeMarkedSucceeded() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    ReflectionTestUtils.setField(this.refundService, "vnpayRefundEnabled", false);
    try {
      final RefundResponse response = this.refundService.requestRefund(request(payment, PAID));

      assertThat(response.getStatus()).isEqualTo(RefundStatus.FAILED);
      // Không phải "UNKNOWN OUTCOME": chưa gọi cổng nên chắc chắn chưa có tiền nào được hoàn.
      assertThat(response.getFailureReason()).contains("turned off").contains("refund manually")
          .doesNotContain("UNKNOWN");
      verify(this.vnPayRefundService, never()).refund(any());

      final RefundResponse done = this.refundService.markSucceeded(response.getRefundId(), "14999999",
          "refunded in the merchant portal", ACTOR);
      assertThat(done.getStatus()).isEqualTo(RefundStatus.SUCCESS);
      assertThat(this.paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
          .isEqualTo(PaymentStatus.REFUNDED);
    } finally {
      ReflectionTestUtils.setField(this.refundService, "vnpayRefundEnabled", true);
    }
  }

  @Test
  void aProviderWithoutRefundSupport_isRecordedAsFailed_withoutCallingAnyGateway() {
    final Payment payment = this.paidPayment(PaymentGateway.STRIPE);

    final RefundResponse response = this.refundService.requestRefund(request(payment, 1000.0));

    assertThat(response.getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(response.getFailureReason()).contains("not supported").contains("refund manually");
    verify(this.vnPayRefundService, never()).refund(any());
    verify(this.razorpayRefundService, never()).refund(any());
  }

  @Test
  void razorpayPartialRefund_isProportionalToTheInrAlreadyCharged_notRepricedAtTodaysRate() {
    final Payment payment = this.paidRazorpayPayment(419_233L);
    when(this.razorpayRefundService.refund(any())).thenReturn(rzpOk("rfnd_1"));

    final RefundResponse response = this.refundService.requestRefund(request(payment, 1_050_000.0));

    final ArgumentCaptor<com.nitditto.service.gateway.RazorpayRefundService.Command> sent =
        ArgumentCaptor.forClass(com.nitditto.service.gateway.RazorpayRefundService.Command.class);
    verify(this.razorpayRefundService).refund(sent.capture());
    // 419.233 paise x 1.050.000 / 1.150.000 = 382.778 paise
    assertThat(sent.getValue().amountMinor()).isEqualTo(382_778L);
    assertThat(sent.getValue().razorpayPaymentId()).isEqualTo("pay_RZP1");
    assertThat(sent.getValue().receipt()).isNotBlank();
    assertThat(response.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    assertThat(response.getProviderTransactionNo()).isEqualTo("rfnd_1");
    assertThat(this.paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
        .isEqualTo(PaymentStatus.REFUNDED);
    verify(this.vnPayRefundService, never()).refund(any());
  }

  @Test
  void razorpayFullRefund_returnsExactlyTheInrThatWasCharged() {
    final Payment payment = this.paidRazorpayPayment(419_233L);
    when(this.razorpayRefundService.refund(any())).thenReturn(rzpOk("rfnd_2"));

    this.refundService.requestRefund(request(payment, PAID));

    final ArgumentCaptor<com.nitditto.service.gateway.RazorpayRefundService.Command> sent =
        ArgumentCaptor.forClass(com.nitditto.service.gateway.RazorpayRefundService.Command.class);
    verify(this.razorpayRefundService).refund(sent.capture());
    assertThat(sent.getValue().amountMinor()).isEqualTo(419_233L);
  }

  @Test
  void razorpayRefundRejected_isRetryableWithoutConfirmation_andUnknownNeedsConfirmation() {
    final Payment payment = this.paidRazorpayPayment(419_233L);
    when(this.razorpayRefundService.refund(any())).thenReturn(new Result(Outcome.UNKNOWN, null, "timeout", null));

    final RefundResponse first = this.refundService.requestRefund(request(payment, PAID));

    assertThat(first.getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(first.getFailureReason()).startsWith("UNKNOWN OUTCOME");
    assertThatThrownBy(() -> this.refundService.retry(first.getRefundId(), false, ACTOR))
        .isInstanceOf(BusinessException.class).hasMessageContaining("confirmNotRefunded");

    when(this.razorpayRefundService.refund(any())).thenReturn(rzpOk("rfnd_3"));
    assertThat(this.refundService.retry(first.getRefundId(), true, ACTOR).getStatus()).isEqualTo(RefundStatus.SUCCESS);
  }

  @Test
  void twoRequestsAtTheSameTime_callTheGatewayExactlyOnce() throws Exception {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenAnswer(invocation -> {
      Thread.sleep(400); // giữ cuộc gọi cổng đủ lâu để request thứ hai chen vào
      return ok("555");
    });
    final ExecutorService pool = Executors.newFixedThreadPool(2);
    final CountDownLatch start = new CountDownLatch(1);
    try {
      final Future<RefundResponse> a = pool.submit(() -> {
        start.await();
        return this.refundService.requestRefund(request(payment, 1_050_000.0));
      });
      final Future<RefundResponse> b = pool.submit(() -> {
        start.await();
        return this.refundService.requestRefund(request(payment, 1_050_000.0));
      });
      start.countDown();

      final RefundResponse ra = a.get(20, TimeUnit.SECONDS);
      final RefundResponse rb = b.get(20, TimeUnit.SECONDS);

      assertThat(ra.getRefundId()).isEqualTo(rb.getRefundId());
    } finally {
      pool.shutdownNow();
    }
    verify(this.vnPayRefundService, times(1)).refund(any());
    assertThat(this.refundRepository.count()).isEqualTo(1);
  }

  @Test
  void list_filtersByStatus() {
    final Payment ok = this.paidPayment(PaymentGateway.VNPAY);
    final Payment bad = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("1"))
        .thenReturn(new Result(Outcome.REJECTED, "99", "boom", null));
    this.refundService.requestRefund(request(ok, 1000.0));
    this.refundService.requestRefund(request(bad, 1000.0));

    assertThat(this.refundService.list(RefundStatus.FAILED, PageRequest.of(0, 10)).getContent())
        .extracting(RefundResponse::getBookingId).containsExactly(bad.getBookingId());
    assertThat(this.refundService.list(null, PageRequest.of(0, 10)).getTotalElements()).isEqualTo(2);
  }

  // ---- HTTP: validation và đường dẫn ----

  @Test
  void endpoint_refundsAndReturnsTheResult() throws Exception {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("42"));

    this.mockMvc.perform(post("/internal/payments/refund").contentType(MediaType.APPLICATION_JSON)
            .content("{\"bookingId\":\"%s\",\"amount\":1050000,\"reason\":\"cancelled\"}".formatted(payment.getBookingId())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"))
        .andExpect(jsonPath("$.data.amount").value(1050000.0))
        .andExpect(jsonPath("$.data.providerTransactionNo").value("42"));
  }

  @Test
  void endpoint_rejectsAnInvalidAmount_with400() throws Exception {
    this.mockMvc.perform(post("/internal/payments/refund").contentType(MediaType.APPLICATION_JSON)
            .content("{\"bookingId\":\"%s\",\"amount\":-5}".formatted(UUID.randomUUID())))
        .andExpect(status().isBadRequest());
    this.mockMvc.perform(post("/internal/payments/refund").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void endpoint_listsFailedRefunds_andRetriesOne() throws Exception {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any()))
        .thenReturn(new Result(Outcome.REJECTED, "91", "nope", null)).thenReturn(ok("9"));
    final RefundResponse failed = this.refundService.requestRefund(request(payment, 1000.0));

    this.mockMvc.perform(get("/api/admin/refunds").param("status", "FAILED"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.content[0].refundId").value(failed.getRefundId().toString()));
    this.mockMvc.perform(post("/api/admin/refunds/{id}/retry", failed.getRefundId())
        .header("X-User-Id", ACTOR.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"));
  }

  // ---- đánh dấu đã hoàn tay ----

  @Test
  void markSucceeded_onFailedRefund_recordsSuccessWithoutCallingTheGateway_andAudits() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(new Result(Outcome.UNKNOWN, null, "timeout", null));
    final RefundResponse failed = this.refundService.requestRefund(request(payment, 1000.0));

    final RefundResponse marked = this.refundService.markSucceeded(failed.getRefundId(), "VNP777", "Refunded in portal", ACTOR);

    assertThat(marked.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    final Refund stored = this.refundRepository.findById(failed.getRefundId()).orElseThrow();
    assertThat(stored.getProviderTransactionNo()).isEqualTo("VNP777");
    assertThat(stored.isOutcomeUnknown()).isFalse();
    assertThat(stored.getFailureReason()).isNull();
    final Payment after = this.paymentRepository.findById(payment.getId()).orElseThrow();
    assertThat(after.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    assertThat(after.getRefundId()).isEqualTo("VNP777");
    verify(this.vnPayRefundService, times(1)).refund(any());

    final AuditEvent event = this.applicationEvents.stream(AuditEvent.class).reduce((a, b) -> b).orElseThrow();
    assertThat(event.action()).isEqualTo("REFUND_MARKED_SUCCEEDED");
    assertThat(event.actorId()).isEqualTo(ACTOR);
    assertThat(event.detail()).containsEntry("previousStatus", "FAILED").containsEntry("providerTransactionNo", "VNP777")
        .containsEntry("reason", "Refunded in portal");
    assertThat(this.applicationEvents.stream(com.nitditto.event.RefundSucceededEvent.class))
        .singleElement().satisfies(e -> assertThat(e.bookingId()).isEqualTo(payment.getBookingId()));

    // Đã đánh dấu: retry chỉ trả kết quả, không gọi cổng lần nữa.
    assertThat(this.refundService.retry(failed.getRefundId(), true, ACTOR).getStatus()).isEqualTo(RefundStatus.SUCCESS);
    verify(this.vnPayRefundService, times(1)).refund(any());
  }

  @Test
  void markSucceeded_onSucceededRefund_isRejected_andKeepsTheGatewayTransaction() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("99887766"));
    final RefundResponse done = this.refundService.requestRefund(request(payment, 1000.0));

    assertThatThrownBy(() -> this.refundService.markSucceeded(done.getRefundId(), "OTHER", "x", ACTOR))
        .isInstanceOf(BusinessException.class).hasMessageContaining("already succeeded");
    assertThat(this.refundRepository.findById(done.getRefundId()).orElseThrow().getProviderTransactionNo())
        .isEqualTo("99887766");
  }

  @Test
  void markSucceeded_onPendingRefund_waitsUntilItIsStale() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    final Refund pending = this.refundRepository.saveAndFlush(Refund.builder().paymentId(payment.getId())
        .bookingId(payment.getBookingId()).userId(payment.getUserId()).amount(1000.0).status(RefundStatus.PENDING)
        .attempts(1).build());

    assertThatThrownBy(() -> this.refundService.markSucceeded(pending.getId(), "VNP1", "x", ACTOR))
        .isInstanceOf(BusinessException.class).hasMessageContaining("still being processed");

    // Lùi ngay trong SQL để không phụ thuộc múi giờ JDBC dùng khi ghi cột.
    assertThat(this.jdbcTemplate.update("update refunds set updated_at = updated_at - interval 20 minute where id = ?",
        (Object) bytes(pending.getId()))).isEqualTo(1);
    assertThat(this.refundService.markSucceeded(pending.getId(), "VNP1", "x", ACTOR).getStatus())
        .isEqualTo(RefundStatus.SUCCESS);
    verify(this.vnPayRefundService, never()).refund(any());
  }

  @Test
  void markSucceededEndpoint_requiresTransactionNoAndReason() throws Exception {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any())).thenReturn(new Result(Outcome.REJECTED, "91", "nope", null));
    final RefundResponse failed = this.refundService.requestRefund(request(payment, 1000.0));

    this.mockMvc.perform(patch("/api/admin/refunds/{id}/mark-succeeded", failed.getRefundId())
            .header("X-User-Id", ACTOR.toString()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"providerTransactionNo\":\" \",\"reason\":\"\"}"))
        .andExpect(status().isBadRequest());
    assertThat(this.refundRepository.findById(failed.getRefundId()).orElseThrow().getStatus())
        .isEqualTo(RefundStatus.FAILED);

    this.mockMvc.perform(patch("/api/admin/refunds/{id}/mark-succeeded", failed.getRefundId())
            .header("X-User-Id", ACTOR.toString()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"providerTransactionNo\":\" VNP55 \",\"reason\":\"Refunded by phone\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"))
        .andExpect(jsonPath("$.data.providerTransactionNo").value("VNP55"));
  }

  // ---- hoàn payment trùng ----

  @Test
  void refundDuplicate_refundsTheFullDuplicate_keepsItDuplicate_andAudits() {
    final Payment real = this.paidPayment(PaymentGateway.VNPAY);
    final Payment duplicate = this.duplicateOf(real);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("55001"));

    final RefundResponse response = this.refundService.refundDuplicate(duplicate.getId(), ACTOR);

    assertThat(response.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    final ArgumentCaptor<VNPayRefundService.Command> sent = ArgumentCaptor.forClass(VNPayRefundService.Command.class);
    verify(this.vnPayRefundService).refund(sent.capture());
    assertThat(sent.getValue().txnRef()).isEqualTo(duplicate.getId().toString());
    assertThat(sent.getValue().amount()).isEqualTo(PAID);
    assertThat(sent.getValue().fullRefund()).isTrue();
    assertThat(sent.getValue().transactionNo()).isEqualTo("14999999");

    final Payment after = this.paymentRepository.findById(duplicate.getId()).orElseThrow();
    assertThat(after.getStatus()).isEqualTo(PaymentStatus.DUPLICATE);
    assertThat(after.getRefundId()).isEqualTo("55001");
    assertThat(this.paymentRepository.findById(real.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.SUCCESS);

    final AuditEvent event = this.applicationEvents.stream(AuditEvent.class).reduce((x, y) -> y).orElseThrow();
    assertThat(event.action()).isEqualTo("DUPLICATE_PAYMENT_REFUNDED");
    assertThat(event.resourceId()).isEqualTo(duplicate.getId());
    assertThat(event.detail()).containsEntry("result", "SUCCESS");

    // Gọi lại: trả khoản hoàn đã có, không gọi cổng lần hai.
    assertThat(this.refundService.refundDuplicate(duplicate.getId(), ACTOR).getRefundId()).isEqualTo(response.getRefundId());
    verify(this.vnPayRefundService, times(1)).refund(any());
  }

  @Test
  void refundDuplicate_rejectsAPaymentThatIsNotDuplicate() {
    final Payment real = this.paidPayment(PaymentGateway.VNPAY);

    assertThatThrownBy(() -> this.refundService.refundDuplicate(real.getId(), ACTOR))
        .isInstanceOf(BusinessException.class).hasMessageContaining("duplicate");
    verify(this.vnPayRefundService, never()).refund(any());
    assertThat(this.refundRepository.findByPaymentId(real.getId())).isEmpty();
  }

  @Test
  void refundDuplicate_unknownOutcome_isNotRetriedAutomatically() {
    final Payment duplicate = this.duplicateOf(this.paidPayment(PaymentGateway.VNPAY));
    when(this.vnPayRefundService.refund(any())).thenReturn(new Result(Outcome.UNKNOWN, null, "timeout", null));

    assertThat(this.refundService.refundDuplicate(duplicate.getId(), ACTOR).getStatus()).isEqualTo(RefundStatus.FAILED);
    assertThat(this.refundService.refundDuplicate(duplicate.getId(), ACTOR).getStatus()).isEqualTo(RefundStatus.FAILED);

    verify(this.vnPayRefundService, times(1)).refund(any());
    final Refund stored = this.refundRepository.findByPaymentId(duplicate.getId()).orElseThrow();
    assertThat(stored.isOutcomeUnknown()).isTrue();
    assertThat(this.paymentRepository.findById(duplicate.getId()).orElseThrow().getRefundId()).isNull();
  }

  @Test
  void cancellingTheBooking_afterTheDuplicateWasRefunded_refundsTheRealPayment() {
    final Payment real = this.paidPayment(PaymentGateway.VNPAY);
    final Payment duplicate = this.duplicateOf(real);
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("55001")).thenReturn(ok("55002"));
    this.refundService.refundDuplicate(duplicate.getId(), ACTOR);

    final RefundResponse cancel = this.refundService.requestRefund(request(real, 1000.0));

    assertThat(cancel.getStatus()).isEqualTo(RefundStatus.SUCCESS);
    assertThat(cancel.getPaymentId()).isEqualTo(real.getId());
    assertThat(this.paymentRepository.findById(real.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
  }

  @Test
  void refundDuplicate_twoAdminsAtOnce_callTheGatewayOnce() throws Exception {
    final Payment duplicate = this.duplicateOf(this.paidPayment(PaymentGateway.VNPAY));
    final CountDownLatch inGateway = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    when(this.vnPayRefundService.refund(any())).thenAnswer(invocation -> {
      inGateway.countDown();
      release.await(5, TimeUnit.SECONDS);
      return ok("55001");
    });
    final ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      final Future<RefundResponse> first = pool.submit(() -> this.refundService.refundDuplicate(duplicate.getId(), ACTOR));
      assertThat(inGateway.await(5, TimeUnit.SECONDS)).isTrue();
      final RefundResponse second = pool.submit(() -> this.refundService.refundDuplicate(duplicate.getId(), ACTOR))
          .get(5, TimeUnit.SECONDS);
      release.countDown();
      assertThat(first.get(5, TimeUnit.SECONDS).getStatus()).isEqualTo(RefundStatus.SUCCESS);
      assertThat(second.getRefundId()).isEqualTo(first.get().getRefundId());
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    verify(this.vnPayRefundService, times(1)).refund(any());
  }

  @Test
  void refundDuplicateEndpoint_refundsThroughTheAdminApi() throws Exception {
    final Payment duplicate = this.duplicateOf(this.paidPayment(PaymentGateway.VNPAY));
    when(this.vnPayRefundService.refund(any())).thenReturn(ok("55001"));

    this.mockMvc.perform(post("/api/admin/payments/{id}/refund-duplicate", duplicate.getId())
            .header("X-User-Id", ACTOR.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUCCESS"));
    this.mockMvc.perform(get("/api/admin/payments").param("status", "DUPLICATE"))
        .andExpect(jsonPath("$.data.content[0].refundId").value("55001"));
  }

  private Payment duplicateOf(final Payment real) {
    return this.paymentRepository.save(Payment.builder().userId(real.getUserId()).bookingId(real.getBookingId())
        .amount(PAID).provider(PaymentGateway.VNPAY).status(PaymentStatus.DUPLICATE).transactionId("14999999")
        .providerCreateDate("20261120100500").build());
  }

  private static byte[] bytes(final UUID id) {
    return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
  }

  // ---- helpers ----

  private Payment paidPayment(final PaymentGateway provider) {
    return this.paymentRepository.save(Payment.builder().userId(UUID.randomUUID()).bookingId(UUID.randomUUID())
        .amount(PAID).provider(provider).status(PaymentStatus.SUCCESS).transactionId("14123456")
        .providerCreateDate("20261120100000").build());
  }

  private static RefundRequest request(final Payment payment, final double amount) {
    return RefundRequest.builder().bookingId(payment.getBookingId()).amount(amount).reason("Booking cancelled")
        .requestedBy("user-1").build();
  }

  private Payment paidRazorpayPayment(final long chargeMinor) {
    return this.paymentRepository.save(Payment.builder().userId(UUID.randomUUID()).bookingId(UUID.randomUUID())
        .amount(PAID).provider(PaymentGateway.RAZORPAY).status(PaymentStatus.SUCCESS).transactionId("pay_RZP1")
        .providerPaymentId("pay_RZP1").chargeCurrency("INR").chargeAmountMinor(chargeMinor).fxRate(274.43)
        .fxMarginPercent(1.0).build());
  }

  private static Result rzpOk(final String refundId) {
    return new Result(Outcome.SUCCESS, "processed", "Refund processed", refundId);
  }

  private static Result ok(final String transactionNo) {
    return new Result(Outcome.SUCCESS, "00", "Confirm Success", transactionNo);
  }

  @Test
  void aRetryThatCallsTheGatewayIsAudited_butARejectedOrNoopRetryIsNot() {
    final Payment payment = this.paidPayment(PaymentGateway.VNPAY);
    when(this.vnPayRefundService.refund(any()))
        .thenReturn(new Result(Outcome.UNKNOWN, null, "Could not complete the VNPay call: ResourceAccessException", null))
        .thenReturn(ok("888"));
    final RefundResponse unknown = this.refundService.requestRefund(request(payment, 1_050_000.0));

    assertThatThrownBy(() -> this.refundService.retry(unknown.getRefundId(), false, ACTOR))
        .isInstanceOf(BusinessException.class);
    assertThat(this.applicationEvents.stream(AuditEvent.class)).isEmpty();

    this.refundService.retry(unknown.getRefundId(), true, ACTOR);
    this.refundService.retry(unknown.getRefundId(), true, ACTOR); // đã SUCCESS: chỉ trả kết quả

    final java.util.List<AuditEvent> audits = this.applicationEvents.stream(AuditEvent.class).toList();
    assertThat(audits).hasSize(1);
    final AuditEvent event = audits.get(0);
    assertThat(event.action()).isEqualTo("REFUND_RETRIED");
    assertThat(event.actorId()).isEqualTo(ACTOR);
    assertThat(event.actorRole()).isEqualTo(UserRole.ROLE_SYSTEM_ADMIN);
    assertThat(event.resourceType()).isEqualTo("REFUND");
    assertThat(event.resourceId()).isEqualTo(unknown.getRefundId());
    assertThat(event.detail()).containsEntry("result", "SUCCESS").containsEntry("confirmNotRefunded", "true");
  }
}
