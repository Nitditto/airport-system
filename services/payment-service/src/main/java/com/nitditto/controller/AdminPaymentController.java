package com.nitditto.controller;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.AdminPaymentFilter;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.service.PaymentService;
import com.nitditto.service.PaymentStats;
import com.nitditto.service.PaymentStatsService;
import com.nitditto.service.RefundService;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/payments")
@RequiredArgsConstructor
public class AdminPaymentController {

  private final PaymentService paymentService;
  private final RefundService refundService;
  private final PaymentStatsService paymentStatsService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<PaymentDTO>>> search(
      @RequestParam(required = false) final PaymentStatus status,
      @RequestParam(required = false) final PaymentGateway provider,
      @RequestParam(required = false) final UUID bookingId,
      @RequestParam(required = false) final Instant from,
      @RequestParam(required = false) final Instant to,
      @RequestParam(required = false) final Boolean refunded,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.paymentService.searchForAdmin(
        new AdminPaymentFilter(status, provider, bookingId, from, to, refunded), pageable)));
  }

  @GetMapping("/stats")
  public ResponseEntity<ApiResponse<PaymentStats>> stats(@RequestParam(defaultValue = "30") final int days) {
    return ResponseEntity.ok(ApiResponse.success(this.paymentStatsService.stats(days)));
  }

  @PostMapping("/{id}/refund-duplicate")
  public ResponseEntity<ApiResponse<RefundResponse>> refundDuplicate(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.refundService.refundDuplicate(id, actorId)));
  }
}
