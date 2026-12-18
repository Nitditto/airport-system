package com.nitditto.controller;

import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.request.RefundRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.service.PaymentService;
import com.nitditto.service.RefundService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chỉ booking-service gọi qua Feign. Gateway không có route cho /internal/**: khách không tự đặt amount
 * (initiate), không hoàn tiền tuỳ ý và không tra thanh toán của booking người khác.
 */
@RestController
@RequestMapping("/internal/payments")
@RequiredArgsConstructor
public class InternalPaymentController {

    private final PaymentService paymentService;
    private final RefundService refundService;

    @PostMapping("/initiate")
    public ResponseEntity<ApiResponse<PaymentInitiateResponse>> initiatePayment(
            @Valid @RequestBody final PaymentInitiateRequest request,
            // IP thật của khách do gateway ghi, booking-service chuyển tiếp: điền vào vnp_IpAddr
            @RequestHeader(value = "X-Forwarded-For", required = false) final String forwardedFor) {
        return ResponseEntity.ok(ApiResponse.success(this.paymentService.initiatePayment(request, forwardedFor)));
    }

    @PostMapping("/refund")
    public ResponseEntity<ApiResponse<RefundResponse>> requestRefund(@Valid @RequestBody final RefundRequest request) {
        return ResponseEntity.ok(ApiResponse.success(this.refundService.requestRefund(request)));
    }

    @PostMapping("/batch-by-ids")
    public ResponseEntity<ApiResponse<Map<UUID, PaymentDTO>>> getPaymentsByBookingIds(
            @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> bookingIds) {
        return ResponseEntity.ok(ApiResponse.success(this.paymentService.getPaymentsByBookingIds(bookingIds)));
    }
}
