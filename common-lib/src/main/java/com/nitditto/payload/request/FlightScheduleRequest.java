package com.nitditto.payload.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlightScheduleRequest {

  @NotNull(message = "Flight ID is required")
  private UUID flightId;

  @NotNull(message = "Departure time is required")
  private LocalTime departureTime;

  @NotNull(message = "Arrival time is required")
  private LocalTime arrivalTime;

  @NotNull(message = "Start date is required")
  private LocalDate startDate;

  @NotNull(message = "End date is required")
  private LocalDate endDate;

  @NotEmpty(message = "Operating days cannot be empty")
  private List<DayOfWeek> operatingDays;

  private Boolean isActive;

  // Bật thì hệ thống chỉ sinh suất bay trong cửa sổ horizon phía trước và job đêm tự bù tiếp; null/false = sinh hết một lần.
  private Boolean autoRenew;
}
