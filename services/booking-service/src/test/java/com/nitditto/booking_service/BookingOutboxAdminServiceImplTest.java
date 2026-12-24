package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.impl.BookingOutboxAdminServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class BookingOutboxAdminServiceImplTest {

  private static final UUID ADMIN = UUID.randomUUID();

  @Mock
  private BookingOutboxRepository outboxRepository;
  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private ApplicationEventPublisher eventPublisher;

  private BookingOutboxAdminServiceImpl service;

  @BeforeEach
  void setUp() {
    this.service = new BookingOutboxAdminServiceImpl(this.outboxRepository, this.bookingRepository,
        this.eventPublisher, Clock.fixed(Instant.parse("2026-12-24T03:00:00Z"), ZoneOffset.UTC));
  }

  private BookingOutboxEvent row(final BookingOutboxEvent.Status status, final BookingStatus bookingStatus,
      final BookingStatus current) {
    final UUID bookingId = UUID.randomUUID();
    final BookingOutboxEvent row = BookingOutboxEvent.builder().eventId(UUID.randomUUID()).bookingId(bookingId)
        .bookingStatus(bookingStatus).status(status).attempts(1).lastError("SerializationException: x").build();
    final UUID id = UUID.randomUUID();
    row.setId(id);
    when(this.outboxRepository.findById(id)).thenReturn(Optional.of(row));
    if (status == BookingOutboxEvent.Status.FAILED && bookingStatus != BookingStatus.PENDING) {
      final Booking booking = Booking.builder().bookingStatus(current).build();
      booking.setId(bookingId);
      when(this.bookingRepository.findById(bookingId)).thenReturn(Optional.of(booking));
    }
    return row;
  }

  @Test
  void requeuesFailedEventAndRecordsAudit() {
    final BookingOutboxEvent row = row(BookingOutboxEvent.Status.FAILED, BookingStatus.CONFIRMED,
        BookingStatus.CONFIRMED);

    assertThat(this.service.retry(row.getId(), ADMIN).status()).isEqualTo(BookingOutboxEvent.Status.PENDING);
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.PENDING);
    verify(this.eventPublisher).publishEvent(any(AuditEvent.class));
  }

  @Test
  void refusesEventThatNoLongerMatchesBooking() {
    final BookingOutboxEvent row = row(BookingOutboxEvent.Status.FAILED, BookingStatus.CONFIRMED,
        BookingStatus.CANCELLED);

    assertThatThrownBy(() -> this.service.retry(row.getId(), ADMIN)).isInstanceOf(BusinessException.class);
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.FAILED);
    verify(this.eventPublisher, never()).publishEvent(any(Object.class));
  }

  @Test
  void refusesPendingEventBecauseItHasNoEmail() {
    final BookingOutboxEvent row = row(BookingOutboxEvent.Status.FAILED, BookingStatus.PENDING, null);

    assertThatThrownBy(() -> this.service.retry(row.getId(), ADMIN)).isInstanceOf(BusinessException.class);
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.FAILED);
  }

  @Test
  void refusesEventThatIsNotFailed() {
    final BookingOutboxEvent row = row(BookingOutboxEvent.Status.PUBLISHED, BookingStatus.CONFIRMED, null);

    assertThatThrownBy(() -> this.service.retry(row.getId(), ADMIN)).isInstanceOf(BusinessException.class);
    assertThat(row.getStatus()).isEqualTo(BookingOutboxEvent.Status.PUBLISHED);
  }
}
