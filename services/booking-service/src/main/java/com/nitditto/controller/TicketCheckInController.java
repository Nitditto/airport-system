package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.TicketResponse;
import com.nitditto.service.TicketCheckInService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/bookings")
public class TicketCheckInController {

  private final TicketCheckInService ticketCheckInService;

  @PostMapping("/{id}/check-in")
  public ResponseEntity<ApiResponse<BookingResponse>> checkInOnline(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.ticketCheckInService.checkInOnline(id, userId)));
  }

  @PostMapping("/airline/tickets/{ticketId}/check-in")
  public ResponseEntity<ApiResponse<TicketResponse>> checkInAtCounter(@PathVariable final UUID ticketId,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.ticketCheckInService.checkInAtCounter(ticketId, userId)));
  }

  @PostMapping("/airline/tickets/{ticketId}/board")
  public ResponseEntity<ApiResponse<TicketResponse>> board(@PathVariable final UUID ticketId,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.ticketCheckInService.board(ticketId, userId)));
  }
}
