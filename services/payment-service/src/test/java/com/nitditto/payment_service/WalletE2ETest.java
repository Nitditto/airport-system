package com.nitditto.payment_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.client.BookingClient;
import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Payment;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.request.RefundRequest;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.repository.PaymentRepository;
import com.nitditto.repository.RefundRepository;
import com.nitditto.service.PaymentService;
import com.nitditto.service.RefundService;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Ví ảo trên MySQL thật: tiền chỉ trừ một lần, chỉ cộng lại một lần. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_payment_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "razorpay.api.key=rzp_test_dummy",
    "razorpay.api.secret=dummy",
    "vnpay.tmn-code=TESTTMN",
    "vnpay.hash-secret=wallet-e2e-secret"
})
@AutoConfigureMockMvc
class WalletE2ETest {

  private static final double START = 20_000_000.0;
  private static final double FARE = 3_000_000.0;

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private PaymentService paymentService;
  @Autowired
  private RefundService refundService;
  @Autowired
  private PaymentRepository paymentRepository;
  @Autowired
  private RefundRepository refundRepository;
  @Autowired
  private com.nitditto.repository.WalletRepository walletRepository;
  @Autowired
  private com.nitditto.repository.WalletEntryRepository walletEntryRepository;
  @MockitoBean
  private BookingClient bookingClient;
  @MockitoBean
  private KafkaTemplate<String, Object> kafkaTemplate;

  @AfterEach
  void cleanUp() {
    this.refundRepository.deleteAll();
    this.paymentRepository.deleteAll();
    this.walletEntryRepository.deleteAll();
    this.walletRepository.deleteAll();
  }

  @Test
  void aNewCustomerStartsWith20Million_grantedOnce() throws Exception {
    final UUID user = UUID.randomUUID();

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START));
    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START));
    this.entries(user).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].type").value("TOP_UP"));
  }

  @Test
  void initiatingMovesNoMoney_verifyingDebitsExactlyOnce() throws Exception {
    final UUID user = UUID.randomUUID();
    final PaymentInitiateResponse initiated = this.initiate(user, UUID.randomUUID(), FARE);
    assertThat(initiated.getCheckoutUrl())
        .isEqualTo("/payment/result?gateway=WALLET&paymentId=" + initiated.getPaymentId());
    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START));

    this.verify(user, initiated.getPaymentId()).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentStatus").value("SUCCESS"));
    this.verify(user, initiated.getPaymentId()).andExpect(status().isOk());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START - FARE));
    this.entries(user).andExpect(jsonPath("$.data.totalElements").value(2));
  }

  @Test
  void twoVerifyCallsAtOnce_debitOnce() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID paymentId = this.initiate(user, UUID.randomUUID(), FARE).getPaymentId();

    final CompletableFuture<Void> first = CompletableFuture.runAsync(() -> this.verifyQuietly(user, paymentId));
    final CompletableFuture<Void> second = CompletableFuture.runAsync(() -> this.verifyQuietly(user, paymentId));
    CompletableFuture.allOf(first, second).join();

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START - FARE));
  }

  @Test
  void anAmountAboveTheBalanceIsRefusedBeforeAnyPaymentIsRecorded() {
    assertThatThrownBy(() -> this.initiate(UUID.randomUUID(), UUID.randomUUID(), START + 1))
        .isInstanceOf(BusinessException.class).hasMessageContaining("Insufficient wallet balance");
    assertThat(this.paymentRepository.count()).isZero();
  }

  @Test
  void aBalanceSpentElsewhereInTheMeantimeStopsTheSecondPayment() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID first = this.initiate(user, UUID.randomUUID(), 15_000_000.0).getPaymentId();
    final UUID second = this.initiate(user, UUID.randomUUID(), 15_000_000.0).getPaymentId();

    this.verify(user, first).andExpect(status().isOk());
    this.verify(user, second).andExpect(status().isBadRequest());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(5_000_000.0));
    assertThat(this.paymentRepository.findById(second).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);
  }

  @Test
  void anotherUserCannotSpendMyPayment() throws Exception {
    final UUID owner = UUID.randomUUID();
    final UUID paymentId = this.initiate(owner, UUID.randomUUID(), FARE).getPaymentId();

    this.verify(UUID.randomUUID(), paymentId).andExpect(status().isForbidden());

    this.wallet(owner).andExpect(jsonPath("$.data.balance").value(START));
  }

  @Test
  void anExpiredPaymentIsNotDebited() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID paymentId = this.initiate(user, UUID.randomUUID(), FARE).getPaymentId();
    final Payment payment = this.paymentRepository.findById(paymentId).orElseThrow();
    payment.setLinkExpiresAt(Instant.now().minusSeconds(1));
    this.paymentRepository.save(payment);

    this.verify(user, paymentId).andExpect(status().isBadRequest());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START));
  }

  @Test
  void aBookingAlreadyPaidAnotherWayIsNotDebited() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID booking = UUID.randomUUID();
    final UUID paymentId = this.initiate(user, booking, FARE).getPaymentId();
    this.paymentRepository.save(Payment.builder().userId(user).bookingId(booking).paidBookingId(booking).amount(FARE)
        .provider(PaymentGateway.VNPAY).status(PaymentStatus.SUCCESS).build());

    this.verify(user, paymentId).andExpect(status().isBadRequest());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START));
  }

  @Test
  void aRefundGoesBackToTheWalletByItself_andOnlyOnce() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID booking = UUID.randomUUID();
    this.verify(user, this.initiate(user, booking, FARE).getPaymentId()).andExpect(status().isOk());
    final RefundRequest request = RefundRequest.builder().bookingId(booking).amount(FARE - 100_000.0)
        .reason("Booking cancelled").requestedBy("user-1").build();

    assertThat(this.refundService.requestRefund(request).getStatus()).isEqualTo(RefundStatus.SUCCESS);
    this.refundService.requestRefund(request);

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START - 100_000.0));
    this.entries(user).andExpect(jsonPath("$.data.totalElements").value(3));
  }

  private PaymentInitiateResponse initiate(final UUID user, final UUID booking, final double amount) {
    return this.paymentService.initiatePayment(PaymentInitiateRequest.builder().userId(user).bookingId(booking)
        .paymentGateway(PaymentGateway.WALLET).amount(amount).expiresAt(Instant.now().plusSeconds(900)).build());
  }

  private ResultActions wallet(final UUID user) throws Exception {
    return this.mockMvc.perform(get("/api/payments/wallet").header("X-User-Id", user));
  }

  private ResultActions entries(final UUID user) throws Exception {
    return this.mockMvc.perform(get("/api/payments/wallet/entries").header("X-User-Id", user));
  }

  private ResultActions verify(final UUID user, final UUID paymentId) throws Exception {
    return this.mockMvc.perform(post("/api/payments/verify").header("X-User-Id", user)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"gateway\":\"WALLET\",\"walletPaymentId\":\"%s\"}".formatted(paymentId)));
  }

  private void verifyQuietly(final UUID user, final UUID paymentId) {
    try {
      this.verify(user, paymentId);
    } catch (final Exception ex) {
      throw new IllegalStateException(ex);
    }
  }
}
