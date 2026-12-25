package com.nitditto.controller;

import com.nitditto.payload.request.FlightInstanceRequest;
import com.nitditto.payload.response.AirlineLoadFactorRow;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.service.FlightInstanceService;
import com.nitditto.service.FlightLoadFactorService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/flight-instances")
public class FlightInstanceController {


  private final FlightInstanceService flightInstanceService;
  private final FlightLoadFactorService flightLoadFactorService;

  // Khai báo trước /{id} để "load-factor" không bị coi là id.
  @GetMapping("/load-factor")
  public ResponseEntity<ApiResponse<AirlineLoadFactorRow>> getOwnLoadFactor(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate to,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.flightLoadFactorService.forOwner(userId, from, to)));
  }

  @PostMapping
  public ResponseEntity<ApiResponse<FlightInstanceResponse>> createFlightInstance(
      @RequestHeader("X-User-Id") final UUID userId,
      @Valid @RequestBody final FlightInstanceRequest flightInstanceRequest) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(
            this.flightInstanceService.createFlightInstance(userId, flightInstanceRequest)));
  }

  // Công khai (gateway cho qua không cần JWT): khai báo trước /{id} để không bị coi là id.
  @GetMapping("/search")
  public ResponseEntity<ApiResponse<Page<FlightInstanceResponse>>> search(
      @RequestParam final UUID departureAirportId,
      @RequestParam final UUID arrivalAirportId,
      @RequestParam final LocalDate onDate,
      @RequestParam(defaultValue = "1") final int passengers,
      @PageableDefault(size = 50, sort = "departureDateTime") final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.flightInstanceService.searchPublic(
        departureAirportId, arrivalAirportId, onDate, passengers, pageable)));
  }

  @PostMapping("/batch-by-ids")
  public ResponseEntity<ApiResponse<Map<UUID, FlightInstanceResponse>>> getByIds(
      @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> ids) {
    return ResponseEntity.ok(ApiResponse.success(this.flightInstanceService.getByIds(ids)));
  }

  @GetMapping("/{id}")
  public ResponseEntity<ApiResponse<FlightInstanceResponse>> getFlightInstance(
      @PathVariable final UUID id) {
    return ResponseEntity.ok(ApiResponse.success(this.flightInstanceService.getFlightInstanceById(id)));
  }

  @GetMapping
  public ResponseEntity<ApiResponse<Page<FlightInstanceResponse>>> getByAirlineId(
      @RequestHeader("X-User-Id") final UUID userId,
      @RequestParam(required = false) final UUID departureAirportId,
      @RequestParam(required = false) final UUID arrivalAirportId,
      @RequestParam(required = false) final UUID flightId,
      @RequestParam(required = false) final LocalDate onDate, final Pageable pageable
  ) {
    return ResponseEntity.ok(ApiResponse.success(
        this.flightInstanceService.getByAirlineId(userId, departureAirportId, arrivalAirportId,
            flightId, onDate, pageable)));
  }

  @PutMapping("/{id}")
  public ResponseEntity<ApiResponse<FlightInstanceResponse>> updateFlightInstance(
      @RequestHeader("X-User-Id") final UUID userId,
      @PathVariable final UUID id,
      @Valid @RequestBody final FlightInstanceRequest flightInstanceRequest) {
    return ResponseEntity.ok(ApiResponse.success(
        this.flightInstanceService.updateFlightInstance(userId, id, flightInstanceRequest)));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteFlightInstance(@RequestHeader("X-User-Id") final UUID userId,
      @PathVariable final UUID id) {
    this.flightInstanceService.deleteFlightInstance(userId, id);
    return ResponseEntity.noContent().build();
  }
}
