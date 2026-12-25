package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.FlightRescheduleService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class FlightRescheduleServiceImpl implements FlightRescheduleService {

  private static final int CHUNK = 200;

  private final BookingRepository bookingRepository;
  private final BookingOutboxRepository outboxRepository;

  @Override
  @Transactional
  public void notifyConfirmedBookings(final FlightInstanceRescheduledEvent event) {
    final List<UUID> bookingIds = this.bookingRepository.findIdsByFlightInstanceIdAndStatusIn(
        event.flightInstanceId(), List.of(BookingStatus.CONFIRMED));
    final List<UUID> eventIds = bookingIds.stream().map(bookingId -> outboxEventId(event, bookingId)).toList();
    final Set<UUID> existing = new HashSet<>();
    for (int from = 0; from < eventIds.size(); from += CHUNK) {
      existing.addAll(this.outboxRepository.findEventIdsIn(eventIds.subList(from, Math.min(from + CHUNK, eventIds.size()))));
    }
    final List<BookingOutboxEvent> rows = new ArrayList<>(bookingIds.size());
    for (int i = 0; i < bookingIds.size(); i++) {
      if (!existing.contains(eventIds.get(i))) {
        rows.add(BookingOutboxEvent.builder().eventId(eventIds.get(i)).bookingId(bookingIds.get(i))
            .bookingStatus(BookingStatus.CONFIRMED).kind(BookingOutboxEvent.Kind.FLIGHT_RESCHEDULED)
            .status(BookingOutboxEvent.Status.PENDING).build());
      }
    }
    this.outboxRepository.saveAll(rows);
    log.info("Queued {} reschedule email(s) for flightInstanceId={} eventId={}", rows.size(), event.flightInstanceId(),
        event.eventId());
  }

  // Id cố định theo (event, booking): event gửi lại sinh đúng id cũ, nên lọc được dòng đã xếp.
  private static UUID outboxEventId(final FlightInstanceRescheduledEvent event, final UUID bookingId) {
    return UUID.nameUUIDFromBytes((event.eventId() + ":" + bookingId).getBytes(StandardCharsets.UTF_8));
  }
}
