package com.nitditto.controller;

import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.SeatChangeResponse;
import com.nitditto.service.SeatChangeService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/bookings")
public class SeatChangeController {

  private final SeatChangeService seatChangeService;

  @PostMapping("/{id}/seats/change")
  public ResponseEntity<ApiResponse<SeatChangeResponse>> changeSeat(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID userId, @RequestBody @Valid final SeatChangeRequest request) {
    return ResponseEntity.ok(ApiResponse.success(this.seatChangeService.changeSeat(id, userId, request)));
  }
}
