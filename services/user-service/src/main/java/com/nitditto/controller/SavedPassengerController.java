package com.nitditto.controller;

import com.nitditto.payload.request.SavedPassengerRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.SavedPassengerResponse;
import com.nitditto.service.SavedPassengerService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me/passengers")
@RequiredArgsConstructor
public class SavedPassengerController {

  private final SavedPassengerService savedPassengerService;

  @GetMapping
  public ResponseEntity<ApiResponse<Page<SavedPassengerResponse>>> getSavedPassengers(
      @RequestHeader("X-User-Id") final UUID userId,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.savedPassengerService.getSavedPassengers(userId, pageable)));
  }

  @PostMapping
  public ResponseEntity<ApiResponse<SavedPassengerResponse>> savePassenger(
      @RequestHeader("X-User-Id") final UUID userId, @RequestBody @Valid final SavedPassengerRequest request) {
    return ResponseEntity.ok(ApiResponse.success(this.savedPassengerService.savePassenger(userId, request)));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteSavedPassenger(@RequestHeader("X-User-Id") final UUID userId,
      @PathVariable("id") final UUID id) {
    this.savedPassengerService.deleteSavedPassenger(userId, id);
    return ResponseEntity.noContent().build();
  }
}
