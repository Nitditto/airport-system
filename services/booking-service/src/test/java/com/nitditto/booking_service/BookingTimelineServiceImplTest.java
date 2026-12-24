package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.model.Ticket;
import com.nitditto.payload.response.BookingTimelineEntry;
import com.nitditto.payload.response.BookingTimelineEntry.Type;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.impl.BookingTimelineServiceImpl;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BookingTimelineServiceImplTest {

  private static final Instant T0 = Instant.parse("2026-12-20T10:00:00Z");

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private BookingOutboxRepository outboxRepository;
  @Mock
  private TicketRepository ticketRepository;
  @InjectMocks
  private BookingTimelineServiceImpl service;

  private final UUID bookingId = UUID.randomUUID();

  @Test
  void ordersMilestones_andTreatsLaterConfirmedRowsAsTicketResends() {
    final Booking booking = new Booking();
    booking.setCreatedAt(T0);
    when(this.bookingRepository.findById(this.bookingId)).thenReturn(Optional.of(booking));
    when(this.outboxRepository.findByBookingIdOrderByCreatedAtAsc(this.bookingId)).thenReturn(List.of(
        outbox(BookingStatus.PENDING, 0, BookingOutboxEvent.Status.SKIPPED, null, null),
        outbox(BookingStatus.CONFIRMED, 300, BookingOutboxEvent.Status.PUBLISHED, null, null),
        outbox(BookingStatus.CONFIRMED, 3600, BookingOutboxEvent.Status.FAILED, null, null),
        outbox(BookingStatus.CANCELLED, 7200, BookingOutboxEvent.Status.PENDING, 1_500_000.0, RefundStatus.PENDING)));
    when(this.ticketRepository.findByBookingId(this.bookingId)).thenReturn(List.of(
        ticket(T0.plusSeconds(302)), ticket(T0.plusSeconds(301)), ticket(null)));

    final List<BookingTimelineEntry> timeline = this.service.timeline(this.bookingId);

    assertThat(timeline).extracting(BookingTimelineEntry::type).containsExactly(
        Type.CREATED, Type.CONFIRMED, Type.TICKETS_ISSUED, Type.TICKET_EMAIL_RESENT, Type.CANCELLED);
    assertThat(timeline.get(1).emailSentAt()).isEqualTo(T0.plusSeconds(305));
    assertThat(timeline.get(2).at()).isEqualTo(T0.plusSeconds(301));
    assertThat(timeline.get(3).emailStatus()).isEqualTo(BookingOutboxEvent.Status.FAILED);
    assertThat(timeline.get(4).refundAmount()).isEqualTo(1_500_000.0);
    assertThat(timeline.get(4).refundStatus()).isEqualTo(RefundStatus.PENDING);
  }

  @Test
  void unknownBooking_is404() {
    when(this.bookingRepository.findById(this.bookingId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.timeline(this.bookingId)).isInstanceOf(ResourceNotFoundException.class);
  }

  private static BookingOutboxEvent outbox(final BookingStatus bookingStatus, final long offsetSeconds,
      final BookingOutboxEvent.Status status, final Double refundAmount, final RefundStatus refundStatus) {
    final BookingOutboxEvent row = BookingOutboxEvent.builder().bookingStatus(bookingStatus).status(status)
        .refundAmount(refundAmount).refundStatus(refundStatus)
        .publishedAt(status == BookingOutboxEvent.Status.PUBLISHED ? T0.plusSeconds(offsetSeconds + 5) : null)
        .build();
    row.setCreatedAt(T0.plusSeconds(offsetSeconds));
    return row;
  }

  private static Ticket ticket(final Instant issuedAt) {
    return Ticket.builder().issuedAt(issuedAt).build();
  }
}
