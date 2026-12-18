package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Chuyến bị hãng huỷ mà booking-service còn phải dọn: ghi ngay khi nhận event, {@code completedAt} đặt khi mọi booking
 * mở của chuyến đã huỷ và hoàn tiền xong. Nhờ đó nếu hoàn tiền lỗi giữa chừng thì job quét vẫn làm tiếp, không phụ
 * thuộc việc Kafka giao lại event.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cancelled_flight_instances", indexes = {
    @Index(name = "idx_cancelled_flight_instance_id", columnList = "flight_instance_id", unique = true),
    @Index(name = "idx_cancelled_flight_completed_at", columnList = "completed_at")
})
public class CancelledFlightInstance extends BaseEntity {

  @Column(name = "flight_instance_id", columnDefinition = "binary(16)", nullable = false)
  private UUID flightInstanceId;

  @Column(name = "completed_at")
  private Instant completedAt;
}
