package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.event.BookingStatusChangedEvent;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Booking;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingCancellationService;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.TicketService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class BookingCancellationServiceImpl implements BookingCancellationService {

  private final BookingRepository bookingRepository;
  private final TicketService ticketService;
  private final ApplicationEventPublisher eventPublisher;

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Booking markCancelled(final UUID bookingId, final BookingRefundService.Outcome refund) {
    // Khoá hàng: hai luồng huỷ cùng lúc (khách bấm hai lần, consumer và job quét) xếp hàng, người sau thấy đã huỷ.
    final Booking booking = this.bookingRepository.findByIdForUpdate(bookingId)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", bookingId));
    if (booking.getBookingStatus() == BookingStatus.CANCELLED) {
      return booking;
    }
    booking.setBookingStatus(BookingStatus.CANCELLED);
    final Booking saved = this.bookingRepository.save(booking);
    this.ticketService.cancelTicketsForBooking(bookingId);
    this.eventPublisher.publishEvent(new BookingStatusChangedEvent(bookingId, BookingStatus.CANCELLED,
        refund.amount(), refund.status()));
    return saved;
  }
}
