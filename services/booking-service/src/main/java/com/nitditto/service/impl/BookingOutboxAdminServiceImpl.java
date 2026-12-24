package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.OutboxEventResponse;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingOutboxAdminService;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingOutboxAdminServiceImpl implements BookingOutboxAdminService {

  private final BookingOutboxRepository outboxRepository;
  private final BookingRepository bookingRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  @Override
  public Page<OutboxEventResponse> list(final BookingOutboxEvent.Status status, final Pageable pageable) {
    return this.outboxRepository.findByStatus(status, pageable).map(OutboxEventResponse::of);
  }

  @Override
  @Transactional
  public OutboxEventResponse retry(final UUID id, final UUID actorId) {
    final BookingOutboxEvent row = this.outboxRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("BookingOutboxEvent", "id", id));
    if (row.getStatus() != BookingOutboxEvent.Status.FAILED) {
      throw new BusinessException("Only FAILED outbox events can be retried; this one is " + row.getStatus());
    }
    // Relay chỉ có topic (và email) cho CONFIRMED/CANCELLED/EXPIRED: gửi lại event PENDING chắc chắn lỗi lần nữa.
    if (row.getBookingStatus() == BookingStatus.PENDING) {
      throw new BusinessException("PENDING booking events have no email and cannot be resent");
    }
    final Booking booking = this.bookingRepository.findById(row.getBookingId())
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", row.getBookingId()));
    if (booking.getBookingStatus() != row.getBookingStatus()) {
      throw new BusinessException("Booking is now " + booking.getBookingStatus() + ", resending a "
          + row.getBookingStatus() + " event would send the wrong email");
    }
    row.setStatus(BookingOutboxEvent.Status.PENDING);
    log.info("Outbox event eventId={} bookingId={} requeued by admin {}", row.getEventId(), row.getBookingId(),
        actorId);
    this.eventPublisher.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
        "BOOKING_OUTBOX_RETRIED", "BOOKING", row.getBookingId(), booking.getAirlineId(),
        Map.of("eventId", row.getEventId().toString(), "bookingStatus", row.getBookingStatus().name(),
            "lastError", String.valueOf(row.getLastError()))));
    return OutboxEventResponse.of(row);
  }
}
