package com.nitditto.controller;

import com.nitditto.enums.RefundStatus;
import com.nitditto.payload.request.MarkRefundSucceededRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.service.RefundService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/refunds")
@RequiredArgsConstructor
public class AdminRefundController {

  private final RefundService refundService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<RefundResponse>>> list(
      @RequestParam(required = false) final RefundStatus status,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.refundService.list(status, pageable)));
  }

  @PostMapping("/{id}/retry")
  public ResponseEntity<ApiResponse<RefundResponse>> retry(@PathVariable("id") final UUID id,
      @RequestParam(defaultValue = "false") final boolean confirmNotRefunded,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.refundService.retry(id, confirmNotRefunded, actorId)));
  }

  @PatchMapping("/{id}/mark-succeeded")
  public ResponseEntity<ApiResponse<RefundResponse>> markSucceeded(@PathVariable("id") final UUID id,
      @Valid @RequestBody final MarkRefundSucceededRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.refundService.markSucceeded(id,
        request.providerTransactionNo().trim(), request.reason().trim(), actorId)));
  }
}
