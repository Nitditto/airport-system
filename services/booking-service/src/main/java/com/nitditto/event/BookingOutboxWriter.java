package com.nitditto.event;

import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.EventIds;
import com.nitditto.repository.BookingOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ghi outbox ĐỒNG BỘ, trong chính transaction đổi trạng thái booking (MANDATORY: không có transaction là lỗi lập trình).
 * Ghi lỗi thì việc đổi trạng thái rollback theo, nên không có trạng thái nào thiếu event.
 */
@Component
@RequiredArgsConstructor
public class BookingOutboxWriter {

  private final BookingOutboxRepository outboxRepository;

  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onStatusChanged(final BookingStatusChangedEvent change) {
    this.outboxRepository.save(BookingOutboxEvent.builder()
        .eventId(EventIds.newEventId())
        .bookingId(change.bookingId())
        .bookingStatus(change.status())
        .refundAmount(change.refundAmount())
        .refundStatus(change.refundStatus())
        .status(BookingOutboxEvent.Status.PENDING)
        .build());
  }
}
