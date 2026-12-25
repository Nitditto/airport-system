package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.impl.FlightRescheduleServiceImpl;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class FlightRescheduleServiceImplTest {

  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final BookingOutboxRepository outboxRepository = mock(BookingOutboxRepository.class);
  private final FlightRescheduleServiceImpl service =
      new FlightRescheduleServiceImpl(this.bookingRepository, this.outboxRepository);

  private final FlightInstanceRescheduledEvent event = FlightInstanceRescheduledEvent.of(UUID.randomUUID(),
      UUID.randomUUID(), LocalDateTime.of(2027, 1, 10, 8, 0), LocalDateTime.of(2027, 1, 10, 10, 0));

  @Test
  @SuppressWarnings("unchecked")
  void queuesOneRescheduleRowPerConfirmedBooking_andSkipsRowsQueuedByTheSameEvent() {
    final UUID first = UUID.randomUUID();
    final UUID second = UUID.randomUUID();
    when(this.bookingRepository.findIdsByFlightInstanceIdAndStatusIn(eq(this.event.flightInstanceId()), any()))
        .thenReturn(List.of(first, second));
    when(this.outboxRepository.findEventIdsIn(any())).thenReturn(List.of());

    this.service.notifyConfirmedBookings(this.event);

    final ArgumentCaptor<List<BookingOutboxEvent>> saved = ArgumentCaptor.forClass(List.class);
    verify(this.outboxRepository).saveAll(saved.capture());
    assertThat(saved.getValue()).extracting(BookingOutboxEvent::getBookingId).containsExactly(first, second);
    assertThat(saved.getValue()).allSatisfy(row -> {
      assertThat(row.getKind()).isEqualTo(BookingOutboxEvent.Kind.FLIGHT_RESCHEDULED);
      assertThat(row.getBookingStatus()).isEqualTo(BookingStatus.CONFIRMED);
      assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.PENDING);
    });

    // Event gửi lại: cùng id dòng outbox, đã có trong DB nên không xếp thêm.
    final List<UUID> queuedIds = new ArrayList<>(saved.getValue().stream().map(BookingOutboxEvent::getEventId).toList());
    when(this.outboxRepository.findEventIdsIn(any())).thenReturn(queuedIds);
    this.service.notifyConfirmedBookings(this.event);

    verify(this.outboxRepository).saveAll(List.of());
  }
}
