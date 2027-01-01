package com.nitditto.repository;

import com.nitditto.model.FlightEventOutbox;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface FlightEventOutboxRepository extends JpaRepository<FlightEventOutbox, UUID> {

  // Khoá dòng để instance thứ hai phải chờ: không gửi trùng và giữ đúng thứ tự.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from FlightEventOutbox o order by o.createdAt, o.id")
  List<FlightEventOutbox> findNextBatch(Pageable page);
}
