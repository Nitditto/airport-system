package com.nitditto;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nitditto.model.Notification;
import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import com.nitditto.repository.NotificationRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** GET /api/admin/notifications trên MySQL thật: các bộ lọc chạy trong SQL. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_notification_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
class AdminNotificationE2ETest {

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private NotificationRepository notificationRepository;

  @AfterEach
  void cleanUp() {
    this.notificationRepository.deleteAll();
  }

  private Notification save(final NotificationType type, final UUID bookingId, final String recipient,
      final NotificationStatus status) {
    return this.notificationRepository.saveAndFlush(Notification.builder().eventId(UUID.randomUUID()).type(type)
        .bookingId(bookingId).recipient(recipient).subject("Subject").status(status).attempts(1).build());
  }

  @Test
  void filtersByStatusTypeBookingAndRecipient() throws Exception {
    final UUID booking = UUID.randomUUID();
    final Notification failed = save(NotificationType.BOOKING_CONFIRMED, booking, "Lan.Tran@example.com",
        NotificationStatus.FAILED);
    save(NotificationType.BOOKING_CANCELLED, booking, "lan.tran@example.com", NotificationStatus.SENT);
    save(NotificationType.BOOKING_EXPIRED, UUID.randomUUID(), "an@example.com", NotificationStatus.SENT);

    this.mockMvc.perform(get("/api/admin/notifications"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(3));
    this.mockMvc.perform(get("/api/admin/notifications").param("status", "FAILED"))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(failed.getId().toString()));
    this.mockMvc.perform(get("/api/admin/notifications").param("type", "BOOKING_EXPIRED"))
        .andExpect(jsonPath("$.data.totalElements").value(1));
    this.mockMvc.perform(get("/api/admin/notifications").param("bookingId", booking.toString()))
        .andExpect(jsonPath("$.data.totalElements").value(2));
    this.mockMvc.perform(get("/api/admin/notifications").param("recipient", "LAN.TRAN@"))
        .andExpect(jsonPath("$.data.totalElements").value(2));
  }

  @Test
  void unknownStatusIsBadRequest() throws Exception {
    this.mockMvc.perform(get("/api/admin/notifications").param("status", "NOPE"))
        .andExpect(status().isBadRequest());
  }
}
