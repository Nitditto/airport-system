package com.nitditto.model;

import com.nitditto.converter.DayOfWeekSetConverter;
import com.nitditto.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "flight_schedules",
        indexes = {
                @Index(name = "idx_flight_schedule_flight", columnList = "flight_id"),
                // Job đêm lọc lịch đang bật tự gia hạn còn hiệu lực.
                @Index(name = "idx_flight_schedule_auto_renew", columnList = "auto_renew, is_active, end_date")
        }
)
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FlightSchedule extends BaseEntity {

  @Column(name = "flight_id", columnDefinition = "binary(16)", nullable = false)
  private UUID flightId;

  @Column(name = "departure_airport_id", columnDefinition = "binary(16)", nullable = false)
  private UUID departureAirportId;

  @Column(name = "arrival_airport_id", columnDefinition = "binary(16)", nullable = false)
  private UUID arrivalAirportId;

  @Column(nullable = false)
  private LocalTime departureTime;

  @Column(nullable = false)
  private LocalTime arrivalTime;

  @Column(nullable = false)
  private LocalDate startDate;

  @Column(nullable = false)
  private LocalDate endDate;

  @Convert(converter = DayOfWeekSetConverter.class)
  // 7 ngày viết đầy đủ ("MONDAY,TUESDAY,...") dài 55 ký tự; length = 32 làm lịch bay hằng ngày bị "Data too long".
  @Column(name = "operating_days", length = 80)
  @Builder.Default
  private Set<DayOfWeek> operatingDays = new HashSet<>();

  @Builder.Default
  private Boolean isActive = true;

  // Nullable có chủ đích: ddl-auto chỉ thêm cột nullable được vào bảng đã có dữ liệu; null coi như false.
  @Column(name = "auto_renew")
  private Boolean autoRenew;

  @Column(name = "generated_until")
  private LocalDate generatedUntil;
}
