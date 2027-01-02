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
@org.springframework.test.context.event.RecordApplicationEvents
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
  @MockitoBean
  private com.nitditto.client.UserClient userClient;
  @Autowired
  private org.springframework.test.context.event.ApplicationEvents applicationEvents;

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
  void eachWalletHasItsOwnCode_thatNeverChanges() throws Exception {
    final UUID user = UUID.randomUUID();

    final String code = this.codeOf(user);

    assertThat(code).matches("SL-[0-9A-F]{8}");
    assertThat(this.codeOf(user)).isEqualTo(code);
    assertThat(this.codeOf(UUID.randomUUID())).isNotEqualTo(code);
  }

  @Test
  void toppingUpAddsMoney_oncePerRequest() throws Exception {
    final UUID user = UUID.randomUUID();
    final UUID request = UUID.randomUUID();

    this.topUp(user, request, 500_000).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.balance").value(START + 500_000));
    this.topUp(user, request, 500_000).andExpect(status().isOk());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(START + 500_000));
    this.entries(user).andExpect(jsonPath("$.data.totalElements").value(2));
  }

  @Test
  void topUpOutsideTheLimitsIsRefused() throws Exception {
    final UUID user = UUID.randomUUID();

    this.topUp(user, UUID.randomUUID(), 9_999).andExpect(status().isBadRequest());
    this.topUp(user, UUID.randomUUID(), 20_000_001).andExpect(status().isBadRequest());
    this.topUp(user, UUID.randomUUID(), 10_000.5).andExpect(status().isBadRequest());
    for (int i = 0; i < 4; i++) {
      this.topUp(user, UUID.randomUUID(), 20_000_000).andExpect(status().isOk());
    }
    this.topUp(user, UUID.randomUUID(), 10_000).andExpect(status().isBadRequest());

    this.wallet(user).andExpect(jsonPath("$.data.balance").value(100_000_000.0));
  }

  @Test
  void transferringMovesMoneyToTheOtherWallet_oncePerRequest() throws Exception {
    final UUID sender = UUID.randomUUID();
    final UUID receiver = UUID.randomUUID();
    final String senderCode = this.codeOf(sender);
    final String receiverCode = this.codeOf(receiver);
    final UUID request = UUID.randomUUID();

    this.transfer(sender, request, receiverCode.toLowerCase(), FARE).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.balance").value(START - FARE));
    this.transfer(sender, request, receiverCode, FARE).andExpect(status().isOk());

    this.wallet(sender).andExpect(jsonPath("$.data.balance").value(START - FARE));
    this.wallet(receiver).andExpect(jsonPath("$.data.balance").value(START + FARE));
    this.mockMvc.perform(get("/api/payments/wallet/entries?direction=OUT").header("X-User-Id", sender))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].type").value("TRANSFER_OUT"))
        .andExpect(jsonPath("$.data.content[0].counterpartyCode").value(receiverCode));
    this.mockMvc.perform(get("/api/payments/wallet/entries?direction=IN").header("X-User-Id", receiver))
        .andExpect(jsonPath("$.data.totalElements").value(2))
        .andExpect(jsonPath("$.data.content[?(@.type == 'TRANSFER_IN')].counterpartyCode").value(senderCode));
  }

  @Test
  void aRefusedTransferChangesNothing() throws Exception {
    final UUID sender = UUID.randomUUID();
    final UUID receiver = UUID.randomUUID();
    final String own = this.codeOf(sender);
    final String other = this.codeOf(receiver);

    this.transfer(sender, UUID.randomUUID(), "SL-00000000", FARE).andExpect(status().isBadRequest());
    this.transfer(sender, UUID.randomUUID(), own, FARE).andExpect(status().isBadRequest());
    this.transfer(sender, UUID.randomUUID(), other, 5_000).andExpect(status().isBadRequest());
    this.topUp(receiver, UUID.randomUUID(), 10_000).andExpect(status().isOk());
    this.transfer(sender, UUID.randomUUID(), other, 20_000_000).andExpect(status().isOk());
    this.transfer(sender, UUID.randomUUID(), other, 10_000).andExpect(status().isBadRequest());

    this.wallet(sender).andExpect(jsonPath("$.data.balance").value(0.0));
    this.wallet(receiver).andExpect(jsonPath("$.data.balance").value(START * 2 + 10_000));
  }

  @Test
  void oppositeTransfersAtOnce_bothSucceed() throws Exception {
    final UUID first = UUID.randomUUID();
    final UUID second = UUID.randomUUID();
    final String firstCode = this.codeOf(first);
    final String secondCode = this.codeOf(second);

    for (int i = 0; i < 5; i++) {
      final CompletableFuture<Void> there = CompletableFuture
          .runAsync(() -> this.transferExpectingOk(first, secondCode));
      final CompletableFuture<Void> back = CompletableFuture
          .runAsync(() -> this.transferExpectingOk(second, firstCode));
      CompletableFuture.allOf(there, back).join();
    }

    this.wallet(first).andExpect(jsonPath("$.data.balance").value(START));
    this.wallet(second).andExpect(jsonPath("$.data.balance").value(START));
  }

  @Test
  void ticketSpendCountsPaymentsLessRefunds_notTransfers() throws Exception {
    final UUID user = UUID.randomUUID();
    final String other = this.codeOf(UUID.randomUUID());
    final UUID paymentId = this.initiate(user, UUID.randomUUID(), FARE).getPaymentId();
    this.verify(user, paymentId).andExpect(status().isOk());
    this.transfer(user, UUID.randomUUID(), other, 1_000_000).andExpect(status().isOk());

    this.wallet(user).andExpect(jsonPath("$.data.ticketSpend").value(FARE));
  }

  private void userNamed(final UUID id, final String fullName, final String email) {
    org.mockito.Mockito.when(this.userClient.getUsersByIds(org.mockito.ArgumentMatchers.any()))
        .thenReturn(org.springframework.http.ResponseEntity.ok(com.nitditto.payload.response.ApiResponse.success(
            java.util.Map.of(id, com.nitditto.payload.dto.UserDTO.builder().id(id).fullName(fullName).email(email)
                .build()))));
  }

  private ResultActions recipient(final UUID user, final String code) throws Exception {
    return this.mockMvc.perform(get("/api/payments/wallet/recipients/" + code).header("X-User-Id", user));
  }

  private ResultActions adjust(final UUID owner, final UUID requestId, final double amount, final String reason)
      throws Exception {
    return this.mockMvc.perform(post("/api/admin/wallets/" + owner + "/adjust")
        .header("X-User-Id", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"requestId\":\"%s\",\"amount\":%s,\"reason\":\"%s\"}".formatted(requestId, amount, reason)));
  }

  @Test
  void theSenderSeesWhoOwnsACode() throws Exception {
    final UUID sender = UUID.randomUUID();
    final UUID receiver = UUID.randomUUID();
    final String own = this.codeOf(sender);
    final String other = this.codeOf(receiver);
    this.userNamed(receiver, "Nguyễn Văn B", "b@example.test");

    this.recipient(sender, other.toLowerCase()).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn B"))
        .andExpect(jsonPath("$.data.code").value(other))
        .andExpect(jsonPath("$.data.email").doesNotExist());
    this.recipient(sender, own).andExpect(status().isBadRequest());
    this.recipient(sender, "SL-00000000").andExpect(status().isBadRequest());
  }

  @Test
  void aTransferNoteIsKeptOnBothSides() throws Exception {
    final UUID sender = UUID.randomUUID();
    final UUID receiver = UUID.randomUUID();
    this.codeOf(sender);
    final String other = this.codeOf(receiver);
    final String body = "{\"requestId\":\"%s\",\"toCode\":\"%s\",\"amount\":10000,\"note\":\"%s\"}";

    this.mockMvc.perform(post("/api/payments/wallet/transfer").header("X-User-Id", sender)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body.formatted(UUID.randomUUID(), other, "a".repeat(101)))).andExpect(status().isBadRequest());
    this.mockMvc.perform(post("/api/payments/wallet/transfer").header("X-User-Id", sender)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body.formatted(UUID.randomUUID(), other, "  Tiền vé  "))).andExpect(status().isOk());

    this.entries(sender).andExpect(jsonPath("$.data.content[?(@.type == 'TRANSFER_OUT')].note").value("Tiền vé"));
    this.entries(receiver).andExpect(jsonPath("$.data.content[?(@.type == 'TRANSFER_IN')].note").value("Tiền vé"));
  }

  @Test
  void anAdminAdjustmentChangesTheBalanceOnce_andIsAudited() throws Exception {
    final UUID owner = UUID.randomUUID();
    this.codeOf(owner);
    final UUID request = UUID.randomUUID();

    this.adjust(owner, request, -500_000, "Nạp nhầm").andExpect(status().isOk())
        .andExpect(jsonPath("$.data.balance").value(START - 500_000));
    this.adjust(owner, request, -500_000, "Nạp nhầm").andExpect(status().isOk());

    this.wallet(owner).andExpect(jsonPath("$.data.balance").value(START - 500_000));
    this.entries(owner).andExpect(jsonPath("$.data.content[?(@.type == 'ADJUSTMENT')].note").value("Nạp nhầm"));
    assertThat(this.applicationEvents.stream(com.nitditto.payload.event.AuditEvent.class)).singleElement()
        .satisfies(event -> assertThat(event.action()).isEqualTo("WALLET_ADJUSTED"));
  }

  @Test
  void aRefusedAdjustmentChangesNothing() throws Exception {
    final UUID owner = UUID.randomUUID();
    this.codeOf(owner);

    this.adjust(owner, UUID.randomUUID(), -START - 1, "Quá số dư").andExpect(status().isBadRequest());
    this.adjust(owner, UUID.randomUUID(), 0, "Bằng không").andExpect(status().isBadRequest());
    this.adjust(owner, UUID.randomUUID(), 10_000, " ").andExpect(status().isBadRequest());
    this.adjust(UUID.randomUUID(), UUID.randomUUID(), 10_000, "Không có ví").andExpect(status().isNotFound());

    this.wallet(owner).andExpect(jsonPath("$.data.balance").value(START));
    assertThat(this.applicationEvents.stream(com.nitditto.payload.event.AuditEvent.class)).isEmpty();
  }

  @Test
  void anAdminFindsWalletsWithTheirOwners() throws Exception {
    final UUID owner = UUID.randomUUID();
    final String code = this.codeOf(owner);
    this.codeOf(UUID.randomUUID());
    this.userNamed(owner, "Trần Thị C", "c@example.test");

    this.mockMvc.perform(get("/api/admin/wallets")).andExpect(jsonPath("$.data.totalElements").value(2));
    this.mockMvc.perform(get("/api/admin/wallets?code=" + code.substring(3).toLowerCase()))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].fullName").value("Trần Thị C"))
        .andExpect(jsonPath("$.data.content[0].email").value("c@example.test"))
        .andExpect(jsonPath("$.data.content[0].balance").value(START));
    this.mockMvc.perform(get("/api/admin/wallets?userIds=" + owner))
        .andExpect(jsonPath("$.data.totalElements").value(1));
    this.mockMvc.perform(get("/api/admin/wallets/" + owner + "/entries"))
        .andExpect(jsonPath("$.data.totalElements").value(1));
    this.mockMvc.perform(get("/api/admin/wallets/" + UUID.randomUUID() + "/entries"))
        .andExpect(status().isNotFound());
  }

  private void transferExpectingOk(final UUID from, final String toCode) {
    try {
      this.transfer(from, UUID.randomUUID(), toCode, 10_000).andExpect(status().isOk());
    } catch (Exception ex) {
      throw new AssertionError(ex);
    }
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

  private ResultActions topUp(final UUID user, final UUID requestId, final double amount) throws Exception {
    return this.mockMvc.perform(post("/api/payments/wallet/top-up").header("X-User-Id", user)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"requestId\":\"%s\",\"amount\":%s}".formatted(requestId, amount)));
  }

  private ResultActions transfer(final UUID user, final UUID requestId, final String toCode, final double amount)
      throws Exception {
    return this.mockMvc.perform(post("/api/payments/wallet/transfer").header("X-User-Id", user)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"requestId\":\"%s\",\"toCode\":\"%s\",\"amount\":%s}".formatted(requestId, toCode, amount)));
  }

  private String codeOf(final UUID user) throws Exception {
    return com.jayway.jsonpath.JsonPath.read(this.wallet(user).andReturn().getResponse().getContentAsString(),
        "$.data.code");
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
