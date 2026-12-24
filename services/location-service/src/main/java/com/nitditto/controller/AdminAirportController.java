package com.nitditto.controller;

import com.nitditto.payload.response.AirportResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.AirportService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/airports")
@RequiredArgsConstructor
public class AdminAirportController {

  private final AirportService airportService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<AirportResponse>>> search(
      @RequestParam(required = false) final String q,
      @RequestParam(required = false) final Boolean active,
      @PageableDefault(size = 20, sort = "iataCode", direction = Sort.Direction.ASC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.airportService.searchForAdmin(q, active, pageable)));
  }
}
