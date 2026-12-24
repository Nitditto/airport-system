package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.request.AdminCreateAirlineRequest;
import com.nitditto.payload.request.AirlineStatusChangeRequest;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.service.AdminAirlineAction;
import com.nitditto.service.AirlineOnboardingService;
import com.nitditto.service.AirlineService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api/admin/airlines")
@RestController
@RequiredArgsConstructor
public class AdminAirlineController {

  private final AirlineService airlineService;
  private final AirlineOnboardingService onboardingService;

  @PostMapping
  public ResponseEntity<ApiResponse<AirlineResponse>> createForOwner(
      @Valid @RequestBody final AdminCreateAirlineRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(this.onboardingService.createForOwner(request, actorId)));
  }

  @PostMapping("/batch-by-owner-ids")
  public ResponseEntity<ApiResponse<Map<UUID, AirlineResponse>>> getByOwnerIds(
      @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> ownerIds) {
    return ResponseEntity.ok(ApiResponse.success(this.airlineService.getAirlinesByOwnerIds(ownerIds)));
  }

  @PostMapping("/{id}/approve")
  public ResponseEntity<ApiResponse<AirlineResponse>> approve(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return this.change(id, AdminAirlineAction.APPROVE, null, actorId);
  }

  @PostMapping("/{id}/reactivate")
  public ResponseEntity<ApiResponse<AirlineResponse>> reactivate(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return this.change(id, AdminAirlineAction.REACTIVATE, null, actorId);
  }

  @PostMapping("/{id}/suspend")
  public ResponseEntity<ApiResponse<AirlineResponse>> suspend(@PathVariable final UUID id,
      @Valid @RequestBody final AirlineStatusChangeRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return this.change(id, AdminAirlineAction.SUSPEND, request.reason(), actorId);
  }

  @PostMapping("/{id}/ban")
  public ResponseEntity<ApiResponse<AirlineResponse>> ban(@PathVariable final UUID id,
      @Valid @RequestBody final AirlineStatusChangeRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return this.change(id, AdminAirlineAction.BAN, request.reason(), actorId);
  }

  private ResponseEntity<ApiResponse<AirlineResponse>> change(final UUID id, final AdminAirlineAction action,
      final String reason, final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.airlineService.changeStatusByAdmin(id, action, reason, actorId)));
  }
}
