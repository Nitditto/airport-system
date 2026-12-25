package com.nitditto.repository;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.BookingOutboxEvent;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface BookingOutboxRepository extends JpaRepository<BookingOutboxEvent, UUID> {

  boolean existsByEventId(UUID eventId);

  Optional<BookingOutboxEvent> findFirstByBookingIdAndBookingStatusAndKindIsNullOrderByCreatedAtDesc(UUID bookingId,
      BookingStatus bookingStatus);

  /** Cũ nhất trước: giữ thứ tự event của cùng một booking (confirmed rồi mới cancelled); id phân xử khi trùng giờ. */
  List<BookingOutboxEvent> findByStatusOrderByCreatedAtAscIdAsc(BookingOutboxEvent.Status status, Pageable pageable);

  Page<BookingOutboxEvent> findByStatus(BookingOutboxEvent.Status status, Pageable pageable);

  List<BookingOutboxEvent> findByBookingIdOrderByCreatedAtAsc(UUID bookingId);

  @Query("select e.eventId from BookingOutboxEvent e where e.eventId in :eventIds")
  List<UUID> findEventIdsIn(@Param("eventIds") Collection<UUID> eventIds);

  @Transactional
  @Modifying
  @Query("delete from BookingOutboxEvent e where e.status in :statuses and e.createdAt < :cutoff")
  int deleteByStatusInBefore(@Param("statuses") List<BookingOutboxEvent.Status> statuses,
      @Param("cutoff") Instant cutoff);
}
