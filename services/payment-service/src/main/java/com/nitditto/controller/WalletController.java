package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.WalletEntryResponse;
import com.nitditto.enums.WalletDirection;
import com.nitditto.payload.request.WalletTopUpRequest;
import com.nitditto.payload.request.WalletTransferRequest;
import com.nitditto.payload.response.WalletResponse;
import com.nitditto.payload.response.WalletRecipientResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import com.nitditto.service.WalletService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments/wallet")
@RequiredArgsConstructor
public class WalletController {

  private final WalletService walletService;

  @GetMapping
  public ResponseEntity<ApiResponse<WalletResponse>> wallet(@RequestHeader("X-User-Id") final UUID userId) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.walletOf(userId)));
  }

  @PostMapping("/top-up")
  public ResponseEntity<ApiResponse<WalletResponse>> topUp(@RequestHeader("X-User-Id") final UUID userId,
      @Valid @RequestBody final WalletTopUpRequest request) {
    this.walletService.topUp(userId, request.requestId(), request.amount());
    return ResponseEntity.ok(ApiResponse.success(this.walletService.walletOf(userId)));
  }

  @PostMapping("/transfer")
  public ResponseEntity<ApiResponse<WalletResponse>> transfer(@RequestHeader("X-User-Id") final UUID userId,
      @Valid @RequestBody final WalletTransferRequest request) {
    this.walletService.transfer(userId, request.requestId(), request.toCode(), request.amount(), request.note());
    return ResponseEntity.ok(ApiResponse.success(this.walletService.walletOf(userId)));
  }

  @GetMapping("/recipients/{code}")
  public ResponseEntity<ApiResponse<WalletRecipientResponse>> recipient(@RequestHeader("X-User-Id") final UUID userId,
      @PathVariable("code") final String code) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.recipient(userId, code)));
  }

  @GetMapping("/entries")
  public ResponseEntity<ApiResponse<Page<WalletEntryResponse>>> entries(
      @RequestHeader("X-User-Id") final UUID userId,
      @RequestParam(required = false) final WalletDirection direction,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.entries(userId, direction, pageable)));
  }
}
