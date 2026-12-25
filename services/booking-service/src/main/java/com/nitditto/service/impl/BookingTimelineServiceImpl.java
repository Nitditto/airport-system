package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.model.Ticket;
import com.nitditto.payload.response.BookingTimelineEntry;
import com.nitditto.payload.response.BookingTimelineEntry.Type;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingTimelineService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingTimelineServiceImpl implements BookingTimelineService {

  private final BookingRepository bookingRepository;
  private final BookingOutboxRepository outboxRepository;
  private final TicketRepository ticketRepository;

  // Booking không lưu lúc xác nhận/huỷ; mỗi lần đổi trạng thái có đúng một dòng outbox ghi cùng transaction,
  // nên dòng outbox là mốc thời gian. Gửi lại vé cũng ghi dòng CONFIRMED: dòng CONFIRMED thứ hai trở đi là gửi lại.
  @Override
  public List<BookingTimelineEntry> timeline(final UUID bookingId) {
    final Booking booking = this.bookingRepository.findById(bookingId)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", bookingId));
    final List<BookingTimelineEntry> entries = new ArrayList<>();
    entries.add(BookingTimelineEntry.of(booking.getCreatedAt(), Type.CREATED));

    boolean confirmed = false;
    for (final BookingOutboxEvent row : this.outboxRepository.findByBookingIdOrderByCreatedAtAsc(bookingId)) {
      if (row.getKind() != null) {
        final Type kindType = switch (row.getKind()) {
          case FLIGHT_RESCHEDULED -> Type.FLIGHT_RESCHEDULED;
          case PAYMENT_FAILED -> Type.PAYMENT_FAILED;
          case REFUND_SUCCEEDED -> Type.REFUNDED;
        };
        entries.add(new BookingTimelineEntry(row.getCreatedAt(), kindType, row.getRefundAmount(),
            row.getRefundStatus(), row.getStatus(), row.getPublishedAt()));
        continue;
      }
      final Type type = switch (row.getBookingStatus()) {
        case CONFIRMED -> confirmed ? Type.TICKET_EMAIL_RESENT : Type.CONFIRMED;
        case CANCELLED -> Type.CANCELLED;
        case EXPIRED -> Type.EXPIRED;
        default -> null;
      };
      if (type == null) {
        continue;
      }
      confirmed |= row.getBookingStatus() == BookingStatus.CONFIRMED;
      entries.add(new BookingTimelineEntry(row.getCreatedAt(), type, row.getRefundAmount(), row.getRefundStatus(),
          row.getStatus(), row.getPublishedAt()));
    }

    this.ticketRepository.findByBookingId(bookingId).stream().map(Ticket::getIssuedAt).filter(Objects::nonNull)
        .min(Comparator.naturalOrder())
        .ifPresent(issuedAt -> entries.add(BookingTimelineEntry.of(issuedAt, Type.TICKETS_ISSUED)));

    // Sắp ổn định: cùng thời điểm thì giữ thứ tự thêm vào (tạo trước, rồi tới các dòng outbox).
    entries.sort(Comparator.comparing(BookingTimelineEntry::at));
    return entries;
  }
}
