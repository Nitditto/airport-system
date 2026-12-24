package com.nitditto.payment_service;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.model.Payment;
import com.nitditto.repository.PaymentRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** GET /api/admin/payments trên MySQL thật: các bộ lọc chạy đúng trong SQL, không chỉ trong code Java. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_payment_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "razorpay.api.key=rzp_test_dummy",
    "razorpay.api.secret=dummy",
    "vnpay.tmn-code=TESTTMN",
    "vnpay.hash-secret=admin-search-secret"
})
@AutoConfigureMockMvc
class AdminPaymentSearchE2ETest {

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private PaymentRepository paymentRepository;

  @AfterEach
  void cleanUp() {
    this.paymentRepository.deleteAll();
  }

  private Payment save(final UUID bookingId, final PaymentGateway provider, final PaymentStatus status) {
    return this.paymentRepository.saveAndFlush(Payment.builder().userId(UUID.randomUUID()).bookingId(bookingId)
        .amount(100.0).provider(provider).status(status).build());
  }

  @Test
  void filtersByStatusProviderBookingAndCreatedWindow() throws Exception {
    final UUID booking = UUID.randomUUID();
    final Payment duplicate = save(booking, PaymentGateway.VNPAY, PaymentStatus.DUPLICATE);
    save(booking, PaymentGateway.VNPAY, PaymentStatus.SUCCESS);
    final Payment razorpay = save(UUID.randomUUID(), PaymentGateway.RAZORPAY, PaymentStatus.FAILED);

    this.mockMvc.perform(get("/api/admin/payments").param("status", "DUPLICATE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(duplicate.getId().toString()));
    this.mockMvc.perform(get("/api/admin/payments").param("provider", "RAZORPAY"))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(razorpay.getId().toString()));
    this.mockMvc.perform(get("/api/admin/payments").param("bookingId", booking.toString()))
        .andExpect(jsonPath("$.data.totalElements").value(2));

    final Instant hourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
    this.mockMvc.perform(get("/api/admin/payments").param("from", hourAgo.toString()))
        .andExpect(jsonPath("$.data.totalElements").value(3));
    this.mockMvc.perform(get("/api/admin/payments").param("to", hourAgo.toString()))
        .andExpect(jsonPath("$.data.totalElements").value(0));
  }

  @Test
  void refundedFilter_separatesDuplicatesStillOwedToTheCustomer() throws Exception {
    final Payment owed = save(UUID.randomUUID(), PaymentGateway.VNPAY, PaymentStatus.DUPLICATE);
    final Payment settled = save(UUID.randomUUID(), PaymentGateway.VNPAY, PaymentStatus.DUPLICATE);
    settled.setRefundId("RF-1");
    this.paymentRepository.saveAndFlush(settled);

    this.mockMvc.perform(get("/api/admin/payments").param("status", "DUPLICATE").param("refunded", "false"))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(owed.getId().toString()));
    this.mockMvc.perform(get("/api/admin/payments").param("status", "DUPLICATE").param("refunded", "true"))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(settled.getId().toString()));
  }

  @Test
  void unknownSortField_isRejected() throws Exception {
    this.mockMvc.perform(get("/api/admin/payments").param("sort", "password"))
        .andExpect(status().isBadRequest());
  }
}
