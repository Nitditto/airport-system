package com.nitditto.payload.request;

import com.nitditto.enums.CabinClassType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/** Tham số lịch giá (bind từ query string): giá thấp nhất mỗi ngày trên một chặng, từ {@code from} tới {@code to}. */
@Getter
@Setter
@NoArgsConstructor
public class FareCalendarRequest {

  @NotNull(message = "Departure airport is required")
  private UUID departureAirportId;

  @NotNull(message = "Arrival airport is required")
  private UUID arrivalAirportId;

  @NotNull(message = "from is required")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate from;

  @NotNull(message = "to is required")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate to;

  @NotNull(message = "Passengers is required")
  @Min(value = 1, message = "At least 1 passenger is required")
  @Max(value = 9, message = "At most 9 passengers are allowed")
  private Integer passengers;

  @NotNull(message = "Cabin class is required")
  private CabinClassType cabinClass;
}
