package com.nitditto.repository;

import com.nitditto.model.CancelledFlightInstance;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface CancelledFlightInstanceRepository extends JpaRepository<CancelledFlightInstance, UUID> {

  Optional<CancelledFlightInstance> findByFlightInstanceId(UUID flightInstanceId);

  // Theo updatedAt (không phải createdAt): bản ghi vừa tạo/mở lại/vừa thất bại đã được chạm nên job quét không giẫm lên
  // consumer, và bản ghi lỗi mãi xuống cuối hàng thay vì chặn các chuyến mới.
  List<CancelledFlightInstance> findByCompletedAtIsNullAndUpdatedAtBeforeOrderByUpdatedAt(Instant cutoff,
      Pageable pageable);

  @Modifying
  @Transactional
  @Query("update CancelledFlightInstance c set c.updatedAt = :now where c.flightInstanceId = :flightInstanceId")
  int touch(@Param("flightInstanceId") UUID flightInstanceId, @Param("now") Instant now);

  @Modifying
  @Transactional
  @Query("update CancelledFlightInstance c set c.completedAt = :now where c.flightInstanceId = :flightInstanceId")
  int markCompleted(@Param("flightInstanceId") UUID flightInstanceId, @Param("now") Instant now);
}
