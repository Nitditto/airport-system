package com.nitditto.controller;

import com.nitditto.payload.request.WalletAdjustRequest;
import com.nitditto.payload.response.AdminWalletResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.WalletEntryResponse;
import com.nitditto.service.WalletService;
import jakarta.validation.Valid;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// Chỉ ADMIN: gateway chặn ở /api/admin/**.
@RestController
@RequestMapping("/api/admin/wallets")
@RequiredArgsConstructor
public class AdminWalletController {

  private final WalletService walletService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<AdminWalletResponse>>> list(
      @RequestParam(required = false) final String code,
      @RequestParam(required = false) final List<UUID> userIds,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.adminWallets(code, userIds, pageable)));
  }

  @GetMapping("/{userId}/entries")
  public ResponseEntity<ApiResponse<Page<WalletEntryResponse>>> entries(@PathVariable("userId") final UUID userId,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.adminEntries(userId, pageable)));
  }

  @PostMapping("/{userId}/adjust")
  public ResponseEntity<ApiResponse<AdminWalletResponse>> adjust(@PathVariable("userId") final UUID userId,
      @Valid @RequestBody final WalletAdjustRequest request, @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.walletService.adjust(actorId, userId, request.requestId(),
        request.amount(), request.reason())));
  }
}
