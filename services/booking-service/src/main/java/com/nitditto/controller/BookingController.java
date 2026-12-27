package com.nitditto.controller;

import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.nitditto.enums.BookingStatus;
import com.nitditto.payload.request.BookingRequest;
import com.nitditto.payload.request.TripBookingRequest;
import com.nitditto.payload.response.AirlineReportRow;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.service.BookingReadAccess;
import com.nitditto.service.BookingReportService;
import com.nitditto.service.BookingService;
import com.nitditto.service.IdempotencyService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/bookings")
@RequiredArgsConstructor
public class BookingController {

  private final BookingService bookingService;
  private final IdempotencyService idempotencyService;
  private final BookingReportService bookingReportService;

  @PostMapping
  public ResponseEntity<ApiResponse<PaymentInitiateResponse>> createBooking(
      @RequestHeader("X-User-Id") final UUID userId,
      @RequestHeader(value = "Idempotency-Key", required = false) final String idempotencyKey,
      @Valid @RequestBody final BookingRequest bookingRequest) {
    // Cùng Idempotency-Key + cùng body: trả lại đúng kết quả lần đầu (vẫn 201), không giữ ghế/tạo booking lần nữa.
    final PaymentInitiateResponse response = this.idempotencyService.execute(userId, idempotencyKey,
        bookingRequest, PaymentInitiateResponse.class,
        () -> this.bookingService.createBooking(bookingRequest, userId));
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
  }

  // Khứ hồi / nhiều chặng: một thanh toán cho cả hành trình.
  @PostMapping("/trip")
  public ResponseEntity<ApiResponse<PaymentInitiateResponse>> createTrip(
      @RequestHeader("X-User-Id") final UUID userId,
      @RequestHeader(value = "Idempotency-Key", required = false) final String idempotencyKey,
      @Valid @RequestBody final TripBookingRequest tripRequest) {
    final PaymentInitiateResponse response = this.idempotencyService.execute(userId, idempotencyKey,
        tripRequest, PaymentInitiateResponse.class, () -> this.bookingService.createTrip(tripRequest, userId));
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
  }

  // Chủ booking, chủ hãng bay của booking đó, hoặc admin được xem. X-User-Id / X-User-Roles do gateway ghi đè từ JWT.
  @GetMapping("/{id}")
  public ResponseEntity<ApiResponse<BookingResponse>> getBookingById(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID userId,
      @RequestHeader(value = "X-User-Roles", required = false) final String roles) {
    return ResponseEntity.ok(ApiResponse.success(
        this.bookingService.getBookingById(id, userId, BookingReadAccess.hasAdminRole(roles))));
  }

  @GetMapping("/airline")
  public ResponseEntity<ApiResponse<Page<BookingResponse>>> getBookingsByAirline(
      @RequestParam(required = false) final String search,
      @RequestParam(required = false) final BookingStatus status,
      @RequestParam(required = false) final UUID flightInstanceId,
      @RequestHeader("X-User-Id") final UUID userId,
      @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(
        this.bookingService.getAllBookingsByAirline(userId, search, status, flightInstanceId, pageable)));
  }

  @GetMapping("/airline/report")
  public ResponseEntity<ApiResponse<AirlineReportRow>> getAirlineReport(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate to,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingReportService.forOwner(userId, from, to)));
  }

  @GetMapping("/airline/flight-instances/{flightInstanceId}/manifest")
  public ResponseEntity<ApiResponse<List<BookingResponse>>> getFlightManifest(
      @PathVariable final UUID flightInstanceId, @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingService.getFlightManifest(userId, flightInstanceId)));
  }

  @GetMapping("/user/history")
  public ResponseEntity<ApiResponse<Page<BookingResponse>>> getBookingsByUser(
      @RequestHeader("X-User-Id") final UUID userId,
      @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingService.getBookingsByUser(userId, pageable)));
  }

  @PatchMapping("/{id}/cancel")
  public ResponseEntity<ApiResponse<BookingResponse>> cancelBooking(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingService.cancelBooking(id, userId)));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteBooking(@PathVariable final UUID id,
      @RequestHeader("X-User-Id") final UUID userId) {
    this.bookingService.deleteBooking(id, userId);
    return ResponseEntity.noContent().build();
  }

}
