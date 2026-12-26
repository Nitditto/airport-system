package com.nitditto.controller;

import com.nitditto.payload.request.BookingLookupRequest;
import com.nitditto.payload.request.BookingLookupViewRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.service.BookingLookupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Công khai (gateway không yêu cầu JWT): không đọc X-User-*.
@RestController
@RequestMapping("/api/bookings/lookup")
@RequiredArgsConstructor
public class BookingLookupController {

  private final BookingLookupService bookingLookupService;

  @PostMapping
  public ResponseEntity<ApiResponse<Void>> requestLink(@RequestBody @Valid final BookingLookupRequest request) {
    this.bookingLookupService.requestLink(request.bookingReference(), request.email());
    return ResponseEntity.ok(ApiResponse.success(null));
  }

  // POST thay vì GET để token không nằm trong URL của request API (log truy cập, lịch sử proxy).
  @PostMapping("/view")
  public ResponseEntity<ApiResponse<BookingResponse>> view(@RequestBody @Valid final BookingLookupViewRequest request) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(this.bookingLookupService.viewByToken(request.token())));
  }
}
