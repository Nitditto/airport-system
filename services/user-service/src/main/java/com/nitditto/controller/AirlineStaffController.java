package com.nitditto.controller;

import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.CreateStaffRequest;
import com.nitditto.payload.request.UserStatusRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.service.AirlineStaffService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** X-Airline-Id do gateway đặt từ hãng của chủ hãng gọi tới, client không tự gửi được. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users/airline-staff")
public class AirlineStaffController {

  private static final String AIRLINE_HEADER = "X-Airline-Id";

  private final AirlineStaffService airlineStaffService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<UserDTO>>> listStaff(
      @RequestHeader(AIRLINE_HEADER) final UUID airlineId, final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.airlineStaffService.listStaff(airlineId, pageable)));
  }

  @PostMapping
  public ResponseEntity<ApiResponse<CreatedUserResponse>> createStaff(
      @RequestHeader("X-User-Id") final UUID ownerId, @RequestHeader(AIRLINE_HEADER) final UUID airlineId,
      @RequestBody @Valid final CreateStaffRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(this.airlineStaffService.createStaff(ownerId, airlineId, request)));
  }

  @PatchMapping("/{id}/status")
  public ResponseEntity<ApiResponse<UserDTO>> updateStaffStatus(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID ownerId, @RequestHeader(AIRLINE_HEADER) final UUID airlineId,
      @RequestBody @Valid final UserStatusRequest request) {
    return ResponseEntity.ok(ApiResponse.success(
        this.airlineStaffService.updateStaffStatus(ownerId, airlineId, id, request.getStatus())));
  }
}
