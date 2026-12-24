package com.nitditto.controller;

import com.nitditto.enums.BookingStatus;
import com.nitditto.payload.request.AdminCancelBookingRequest;
import com.nitditto.payload.response.AirlineReportRow;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.BookingStatsResponse;
import com.nitditto.payload.response.BookingTimelineEntry;
import com.nitditto.service.AdminBookingFilter;
import com.nitditto.service.BookingReportService;
import com.nitditto.service.BookingService;
import com.nitditto.service.BookingStatsService;
import com.nitditto.service.BookingTimelineService;
import jakarta.validation.Valid;
import java.time.Instant;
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
@RequestMapping("/api/admin/bookings")
@RequiredArgsConstructor
public class AdminBookingController {

  private final BookingService bookingService;
  private final BookingStatsService bookingStatsService;
  private final BookingReportService bookingReportService;
  private final BookingTimelineService bookingTimelineService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<BookingResponse>>> search(
      @RequestParam(required = false) final String search,
      @RequestParam(required = false) final UUID userId,
      @RequestParam(required = false) final UUID airlineId,
      @RequestParam(required = false) final UUID flightInstanceId,
      @RequestParam(required = false) final BookingStatus status,
      @RequestParam(required = false) final Instant from,
      @RequestParam(required = false) final Instant to,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingService.searchForAdmin(
        new AdminBookingFilter(search, userId, airlineId, flightInstanceId, status, from, to), pageable)));
  }

  @GetMapping("/stats")
  public ResponseEntity<ApiResponse<BookingStatsResponse>> stats(@RequestParam(defaultValue = "30") final int days) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingStatsService.stats(days)));
  }

  @GetMapping("/report")
  public ResponseEntity<ApiResponse<List<AirlineReportRow>>> report(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate to) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingReportService.byAirline(from, to)));
  }

  @GetMapping("/{id}/timeline")
  public ResponseEntity<ApiResponse<List<BookingTimelineEntry>>> timeline(@PathVariable("id") final UUID id) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingTimelineService.timeline(id)));
  }

  @PostMapping("/{id}/cancel")
  public ResponseEntity<ApiResponse<BookingResponse>> cancel(@PathVariable("id") final UUID id,
      @Valid @RequestBody final AdminCancelBookingRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(
        this.bookingService.cancelByAdmin(id, request.refundMode(), request.reason().trim(), actorId)));
  }

  @PostMapping("/{id}/resend-ticket")
  public ResponseEntity<ApiResponse<Void>> resendTicket(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    this.bookingService.resendTicketByAdmin(id, actorId);
    return ResponseEntity.ok(ApiResponse.success(null));
  }
}
