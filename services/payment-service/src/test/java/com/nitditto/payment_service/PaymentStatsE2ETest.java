package com.nitditto.payment_service;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.model.Payment;
import com.nitditto.repository.PaymentRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** GET /api/admin/payments/stats trên MySQL thật: chỉ cộng payment đã thu (SUCCESS, REFUNDED) vào ngày hôm nay. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_payment_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "razorpay.api.key=rzp_test_dummy",
    "razorpay.api.secret=dummy",
    "vnpay.tmn-code=TESTTMN",
    "vnpay.hash-secret=stats-secret"
})
@AutoConfigureMockMvc
class PaymentStatsE2ETest {

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private PaymentRepository paymentRepository;

  @AfterEach
  void cleanUp() {
    this.paymentRepository.deleteAll();
  }

  private void save(final double amount, final PaymentStatus status) {
    this.paymentRepository.saveAndFlush(Payment.builder().userId(UUID.randomUUID()).bookingId(UUID.randomUUID())
        .amount(amount).provider(PaymentGateway.VNPAY).status(status).build());
  }

  @Test
  void sumsCollectedPaymentsIntoToday() throws Exception {
    save(1_000_000, PaymentStatus.SUCCESS);
    save(500_000, PaymentStatus.REFUNDED);
    save(900_000, PaymentStatus.DUPLICATE);
    save(700_000, PaymentStatus.FAILED);

    this.mockMvc.perform(get("/api/admin/payments/stats").param("days", "7"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.daily.length()").value(7))
        .andExpect(jsonPath("$.data.daily[0].collected").value(0.0))
        .andExpect(jsonPath("$.data.daily[6].collected").value(1_500_000.0))
        .andExpect(jsonPath("$.data.daily[6].payments").value(2));
  }

  @Test
  void rejectsTooLongWindow() throws Exception {
    this.mockMvc.perform(get("/api/admin/payments/stats").param("days", "91")).andExpect(status().isBadRequest());
  }
}
