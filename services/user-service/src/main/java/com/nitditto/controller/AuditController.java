package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.AuditLogResponse;
import com.nitditto.service.AuditService;
import java.time.Instant;
import java.util.UUID;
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
@RequiredArgsConstructor
@RequestMapping("/api/admin/audit")
public class AuditController {

  private final AuditService auditService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<AuditLogResponse>>> search(
      @RequestParam(required = false) final UUID actorId,
      @RequestParam(required = false) final String action,
      @RequestParam(required = false) final String resourceType,
      @RequestParam(required = false) final UUID resourceId,
      @RequestParam(required = false) final Instant from,
      @RequestParam(required = false) final Instant to,
      @PageableDefault(size = 20, sort = "occurredAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(
        this.auditService.search(actorId, action, resourceType, resourceId, from, to, pageable)));
  }
}
