package com.nitditto.controller;

import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.request.FareRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FareCopyResponse;
import com.nitditto.payload.response.FareResponse;
import com.nitditto.service.FareCopyService;
import com.nitditto.service.FareService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/fares")
@RequiredArgsConstructor
public class FareController {

    private final FareService fareService;
    private final FareCopyService fareCopyService;

    @PostMapping
    public ResponseEntity<ApiResponse<FareResponse>> createFare(
            @RequestHeader("X-User-Id") final UUID userId,
            @Valid @RequestBody final FareRequest fareRequest) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(this.fareService.createFare(userId, fareRequest)));
    }

    @PostMapping("/copy")
    public ResponseEntity<ApiResponse<FareCopyResponse>> copyFares(@RequestHeader("X-User-Id") final UUID userId,
            @RequestBody @Valid final FlightCopyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(this.fareCopyService.copyFares(userId, request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Page<FareResponse>>> getFares(final Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(this.fareService.getFares(pageable)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<FareResponse>> getFareById(@PathVariable("id") final UUID fareId) {
        return ResponseEntity.ok(ApiResponse.success(this.fareService.getFareById(fareId)));
    }

    @GetMapping("/flight/{flightId}/cabin-class/{cabinClassId}")
    public ResponseEntity<ApiResponse<List<FareResponse>>> getFaresByFlightAndCabinClass(
            @PathVariable final UUID flightId, @PathVariable final UUID cabinClassId) {
        return ResponseEntity.ok(
                ApiResponse.success(this.fareService.getFaresByFlightIdAndCabinClassId(flightId, cabinClassId)));
    }

    @PostMapping("/batch-by-ids")
    public ResponseEntity<ApiResponse<Map<UUID, FareResponse>>> getFaresByIds(
            @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> fareIds) {
        return ResponseEntity.ok(ApiResponse.success(this.fareService.getFareByIds(fareIds)));
    }

    @PostMapping("/search")
    public ResponseEntity<ApiResponse<Map<UUID, FareResponse>>> getLowestFarePerFlight(
            @RequestBody final List<UUID> flightIds, @RequestParam final UUID cabinClassId) {
        return ResponseEntity.ok(
                ApiResponse.success(this.fareService.getLowestFarePerFlight(flightIds, cabinClassId)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<FareResponse>> updateFare(@RequestHeader("X-User-Id") final UUID userId,
            @PathVariable("id") final UUID fareId,
            @Valid @RequestBody final FareRequest fareRequest) {
        return ResponseEntity.ok(ApiResponse.success(this.fareService.updateFare(userId, fareId, fareRequest)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteFare(@RequestHeader("X-User-Id") final UUID userId,
            @PathVariable("id") final UUID fareId) {
        this.fareService.deleteFareById(userId, fareId);
        return ResponseEntity.noContent().build();
    }

}
