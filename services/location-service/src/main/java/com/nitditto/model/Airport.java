package com.nitditto.model;

import com.nitditto.embeddable.Address;
import com.nitditto.embeddable.GeoCode;
import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(
        name = "airports",
        indexes = @Index(name = "idx_airport_city", columnList = "city_id")
)
public class Airport extends BaseEntity {

  @Column(nullable = false, unique = true, length = 3)
  private String iataCode;

  @Column(nullable = false)
  private String name;

  @Embedded
  private Address address;

  @Embedded
  private GeoCode geoCode;

  @Column(name = "time_zone_id", length = 50)
  private String timeZone;

  @Column(name = "city_id", columnDefinition = "binary(16)", nullable = false)
  private UUID cityId;

  // Không xoá cứng: chuyến bay cũ vẫn trỏ tới id này. DEFAULT 1 để ddl-auto thêm cột không ẩn mọi sân bay cũ.
  @Builder.Default
  @Column(name = "active", nullable = false, columnDefinition = "bit(1) not null default 1")
  private boolean active = true;
}
