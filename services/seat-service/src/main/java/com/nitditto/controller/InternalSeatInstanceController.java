package com.nitditto.controller;

import com.nitditto.payload.request.SeatHoldRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.SeatHoldService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Chỉ booking-service gọi qua Feign. Gateway không có route cho /internal/** nên khách không với tới được. */
@RestController
@RequestMapping("/internal/seat-instances")
@RequiredArgsConstructor
public class InternalSeatInstanceController {

  private final SeatHoldService seatHoldService;

  @PostMapping("/confirm-booked")
  public ResponseEntity<ApiResponse<Void>> confirmBooked(
      @RequestHeader("X-User-Id") final UUID userId, @Valid @RequestBody final SeatHoldRequest request) {
    this.seatHoldService.confirmBooked(userId, request.getSeatInstanceIds());
    return ResponseEntity.ok(ApiResponse.success(null));
  }

  @PostMapping("/free")
  public ResponseEntity<ApiResponse<Void>> free(@Valid @RequestBody final SeatHoldRequest request) {
    this.seatHoldService.free(request.getSeatInstanceIds());
    return ResponseEntity.ok(ApiResponse.success(null));
  }
}
