package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Event chuyến bay chờ gửi Kafka; ghi cùng transaction với thay đổi của chuyến, gửi xong thì xoá. */
@Entity
@Table(name = "flight_event_outbox",
    indexes = @Index(name = "idx_flight_event_outbox_created", columnList = "created_at"))
@Getter
@Setter
@NoArgsConstructor
public class FlightEventOutbox extends BaseEntity {

  @Column(nullable = false)
  private String topic;

  @Column(nullable = false)
  private String eventKey;

  @Column(nullable = false)
  private String eventType;

  @Column(nullable = false, columnDefinition = "text")
  private String payload;

  private int attempts;

  @Column(length = 500)
  private String lastError;
}
