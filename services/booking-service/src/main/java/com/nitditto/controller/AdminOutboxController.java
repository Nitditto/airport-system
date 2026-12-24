package com.nitditto.controller;

import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.OutboxEventResponse;
import com.nitditto.service.BookingOutboxAdminService;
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
@RequestMapping("/api/admin/ops/outbox")
@RequiredArgsConstructor
public class AdminOutboxController {

  private final BookingOutboxAdminService outboxAdminService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<OutboxEventResponse>>> list(
      @RequestParam(defaultValue = "FAILED") final BookingOutboxEvent.Status status,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.ASC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.outboxAdminService.list(status, pageable)));
  }

  @PostMapping("/{id}/retry")
  public ResponseEntity<ApiResponse<OutboxEventResponse>> retry(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok(ApiResponse.success(this.outboxAdminService.retry(id, actorId)));
  }
}
