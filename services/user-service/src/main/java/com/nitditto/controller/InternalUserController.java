package com.nitditto.controller;

import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.UserService;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Chỉ service khác gọi (Feign): gateway không có route tới /internal/**.
@RequestMapping("/internal/users")
@RestController
@RequiredArgsConstructor
public class InternalUserController {

  private final UserService userService;

  @GetMapping("/{id}/token-version")
  public ResponseEntity<ApiResponse<Integer>> getTokenVersion(@PathVariable final UUID id) {
    return ResponseEntity.ok(ApiResponse.success(this.userService.getTokenVersion(id)));
  }

  @PostMapping("/batch-by-ids")
  public ResponseEntity<ApiResponse<Map<UUID, UserDTO>>> getUsersByIds(
      @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> ids) {
    return ResponseEntity.ok(ApiResponse.success(this.userService.getUsersByIds(ids)));
  }
}
