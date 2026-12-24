package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.Gender;
import com.nitditto.model.Booking;
import com.nitditto.model.Passenger;
import com.nitditto.payload.response.BookingStatsResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.PassengerRepository;
import com.nitditto.repository.spec.BookingSpecs;
import com.nitditto.service.AdminBookingFilter;
import com.nitditto.service.BookingStatsService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Bộ lọc GET /api/admin/bookings chạy trong SQL trên MySQL thật ({@code airline_booking_test}). */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_booking_test?createDatabaseIfNotExist=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "eureka.client.enabled=false",
    "spring.kafka.listener.auto-startup=false"
})
class AdminBookingSearchE2ETest {

  @Autowired
  private BookingRepository bookingRepository;
  @Autowired
  private PassengerRepository passengerRepository;
  @Autowired
  private BookingStatsService bookingStatsService;

  @AfterEach
  void cleanUp() {
    this.passengerRepository.deleteAll();
    this.bookingRepository.deleteAll();
  }

  private Booking save(final String reference, final UUID userId, final UUID airlineId, final UUID instanceId,
      final BookingStatus status) {
    return this.bookingRepository.saveAndFlush(Booking.builder().bookingReference(reference).userId(userId)
        .flightId(UUID.randomUUID()).flightInstanceId(instanceId).airlineId(airlineId).bookingStatus(status).build());
  }

  private List<String> refs(final AdminBookingFilter filter) {
    return this.bookingRepository.findAll(BookingSpecs.forAdmin(filter)).stream().map(Booking::getBookingReference)
        .sorted().toList();
  }

  private static AdminBookingFilter none() {
    return new AdminBookingFilter(null, null, null, null, null, null, null);
  }

  @Test
  void eachFilterNarrowsTheResult() {
    final UUID user = UUID.randomUUID();
    final UUID airline = UUID.randomUUID();
    final UUID instance = UUID.randomUUID();
    final Booking first = save("ABC111", user, airline, instance, BookingStatus.CONFIRMED);
    save("ABC222", user, UUID.randomUUID(), UUID.randomUUID(), BookingStatus.CANCELLED);
    save("XYZ333", UUID.randomUUID(), airline, UUID.randomUUID(), BookingStatus.PENDING);
    this.passengerRepository.saveAndFlush(Passenger.builder().firstName("Lan").lastName("Tran")
        .email("lan.tran@example.com").dateOfBirth(LocalDate.of(1990, 1, 1)).gender(Gender.FEMALE)
        .bookingId(first.getId()).build());

    assertThat(refs(none())).containsExactly("ABC111", "ABC222", "XYZ333");
    assertThat(refs(new AdminBookingFilter(null, user, null, null, null, null, null))).containsExactly("ABC111", "ABC222");
    assertThat(refs(new AdminBookingFilter(null, null, airline, null, null, null, null))).containsExactly("ABC111", "XYZ333");
    assertThat(refs(new AdminBookingFilter(null, null, null, instance, null, null, null))).containsExactly("ABC111");
    assertThat(refs(new AdminBookingFilter(null, null, null, null, BookingStatus.CANCELLED, null, null)))
        .containsExactly("ABC222");
    assertThat(refs(new AdminBookingFilter("xyz", null, null, null, null, null, null))).containsExactly("XYZ333");
    assertThat(refs(new AdminBookingFilter("LAN.TRAN@", null, null, null, null, null, null))).containsExactly("ABC111");
    assertThat(refs(new AdminBookingFilter(null, user, null, null, BookingStatus.CONFIRMED, null, null)))
        .containsExactly("ABC111");

    final Instant hourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
    assertThat(refs(new AdminBookingFilter(null, null, null, null, null, hourAgo, null))).hasSize(3);
    assertThat(refs(new AdminBookingFilter(null, null, null, null, null, null, hourAgo))).isEmpty();
  }

  @Test
  void statsCountTodayByStatusAndAllTimeByStatus() {
    save("STA111", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), BookingStatus.CONFIRMED);
    save("STA222", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), BookingStatus.CONFIRMED);
    save("STA333", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), BookingStatus.CANCELLED);

    final BookingStatsResponse stats = this.bookingStatsService.stats(7);

    assertThat(stats.daily()).hasSize(7);
    assertThat(stats.daily().get(6).created()).containsEntry(BookingStatus.CONFIRMED, 2L)
        .containsEntry(BookingStatus.CANCELLED, 1L);
    assertThat(stats.byStatus()).containsEntry(BookingStatus.CONFIRMED, 2L).containsEntry(BookingStatus.PENDING, 0L);
  }
}
