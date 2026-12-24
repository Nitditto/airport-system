package com.nitditto.controller;

import com.nitditto.model.NotificationStatus;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.NotificationResponse;
import com.nitditto.service.NotificationFilter;
import com.nitditto.service.NotificationQueryService;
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
@RequestMapping("/api/admin/notifications")
@RequiredArgsConstructor
public class AdminNotificationController {

  private final NotificationQueryService notificationQueryService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<NotificationResponse>>> search(
      @RequestParam(required = false) final NotificationStatus status,
      @RequestParam(required = false) final NotificationType type,
      @RequestParam(required = false) final UUID bookingId,
      @RequestParam(required = false) final String recipient,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.notificationQueryService.search(
        new NotificationFilter(status, type, bookingId, recipient), pageable)));
  }
}
