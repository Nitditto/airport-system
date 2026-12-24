package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.AirlineService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Chỉ service khác gọi (Feign): gateway không có route tới /internal/**.
@RequestMapping("/internal/airlines")
@RestController
@RequiredArgsConstructor
public class InternalAirlineController {

  private final AirlineService airlineService;

  // Số hãng bị khoá luôn nhỏ (do admin quyết định), nên không phân trang.
  @GetMapping("/locked-ids")
  public ResponseEntity<ApiResponse<List<UUID>>> getLockedAirlineIds() {
    return ResponseEntity.ok(ApiResponse.success(this.airlineService.getLockedAirlineIds()));
  }
}
