package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.service.BookingService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chỉ payment-service gọi qua Feign, ngay sau khi xác minh thanh toán. Service tự kiểm lại với payment-service
 * rằng có thanh toán SUCCESS nên đơn chưa trả tiền không xác nhận được.
 */
@RestController
@RequestMapping("/internal/bookings")
@RequiredArgsConstructor
public class InternalBookingController {

  private final BookingService bookingService;

  @PatchMapping("/{id}/confirm-payment")
  public ResponseEntity<ApiResponse<BookingResponse>> confirmPayment(@PathVariable final UUID id) {
    return ResponseEntity.ok(ApiResponse.success(this.bookingService.confirmPayment(id)));
  }
}
