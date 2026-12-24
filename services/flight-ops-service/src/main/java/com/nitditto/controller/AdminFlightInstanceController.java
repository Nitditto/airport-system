package com.nitditto.controller;

import com.nitditto.enums.FlightStatus;
import com.nitditto.payload.request.AdminCancelFlightInstanceRequest;
import com.nitditto.payload.response.AirlineLoadFactorRow;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.service.AdminFlightInstanceFilter;
import com.nitditto.service.FlightInstanceService;
import com.nitditto.service.FlightLoadFactorService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/flight-instances")
@RequiredArgsConstructor
public class AdminFlightInstanceController {

  private final FlightInstanceService flightInstanceService;
  private final FlightLoadFactorService flightLoadFactorService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<FlightInstanceResponse>>> search(
      @RequestParam(required = false) final UUID airlineId,
      @RequestParam(required = false) final UUID departureAirportId,
      @RequestParam(required = false) final UUID arrivalAirportId,
      @RequestParam(required = false) final FlightStatus status,
      @RequestParam(required = false) final LocalDate from,
      @RequestParam(required = false) final LocalDate to,
      @PageableDefault(size = 20, sort = "departureDateTime", direction = Sort.Direction.ASC)
      final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.flightInstanceService.searchForAdmin(
        new AdminFlightInstanceFilter(airlineId, departureAirportId, arrivalAirportId, status, from, to), pageable)));
  }

  @GetMapping("/load-factor")
  public ResponseEntity<ApiResponse<List<AirlineLoadFactorRow>>> loadFactor(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate to) {
    return ResponseEntity.ok(ApiResponse.success(this.flightLoadFactorService.byAirline(from, to)));
  }

  @PostMapping("/{id}/cancel")
  public ResponseEntity<ApiResponse<FlightInstanceResponse>> cancel(@PathVariable("id") final UUID id,
      @Valid @RequestBody final AdminCancelFlightInstanceRequest request,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(
        this.flightInstanceService.cancelByAdmin(id, request.reason().trim(), actorId)));
  }
}
