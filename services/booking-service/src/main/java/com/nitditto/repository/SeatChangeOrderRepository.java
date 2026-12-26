package com.nitditto.repository;

import com.nitditto.model.SeatChangeOrder;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SeatChangeOrderRepository extends JpaRepository<SeatChangeOrder, UUID> {

  // Khoá để kết quả thanh toán về qua Kafka và HTTP cùng lúc chỉ đổi ghế một lần.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from SeatChangeOrder o where o.id = :id")
  Optional<SeatChangeOrder> findByIdForUpdate(@Param("id") UUID id);

  List<SeatChangeOrder> findByBookingIdAndStatus(UUID bookingId, SeatChangeOrder.Status status);
}
