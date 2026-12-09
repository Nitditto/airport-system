package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.event.BookingStatusChangedEvent;
import com.nitditto.model.Booking;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.TicketService;
import com.nitditto.service.impl.BookingCancellationServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class BookingCancellationServiceImplTest {

  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final TicketService ticketService = mock(TicketService.class);
  private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
  private final BookingCancellationServiceImpl service = new BookingCancellationServiceImpl(this.bookingRepository,
      this.ticketService, this.eventPublisher);

  private Booking lockedBooking(final BookingStatus status) {
    final Booking booking = Booking.builder().bookingStatus(status).build();
    booking.setId(UUID.randomUUID());
    when(this.bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
    when(this.bookingRepository.save(booking)).thenReturn(booking);
    return booking;
  }

  @Test
  void markCancelled_cancelsTicketsAndPublishesOnce() {
    final Booking booking = lockedBooking(BookingStatus.CONFIRMED);

    this.service.markCancelled(booking.getId(), BookingRefundService.Outcome.notApplicable());

    assertThat(booking.getBookingStatus()).isEqualTo(BookingStatus.CANCELLED);
    verify(this.ticketService).cancelTicketsForBooking(booking.getId());
    verify(this.eventPublisher).publishEvent(any(BookingStatusChangedEvent.class));
  }

  @Test
  void markCancelled_onAnAlreadyCancelledBooking_doesNothingAgain() {
    final Booking booking = lockedBooking(BookingStatus.CANCELLED);

    this.service.markCancelled(booking.getId(), BookingRefundService.Outcome.notApplicable());

    verify(this.bookingRepository, never()).save(any());
    verify(this.ticketService, never()).cancelTicketsForBooking(any());
    verify(this.eventPublisher, never()).publishEvent(any(Object.class));
  }
}
