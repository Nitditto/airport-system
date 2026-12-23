package com.nitditto.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.nitditto.payload.request.ApplySeatTemplateRequest;
import com.nitditto.payload.response.AircraftSeatTemplateResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.service.AircraftSeatTemplateService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/aircraft-seat-templates")
@RequiredArgsConstructor
public class AircraftSeatTemplateController {

    private final AircraftSeatTemplateService aircraftSeatTemplateService;

    // Danh mục mẫu cố định trong code (khoảng chục mẫu) nên không phân trang.
    @GetMapping
    public ResponseEntity<ApiResponse<List<AircraftSeatTemplateResponse>>> getTemplates() {
        return ResponseEntity.ok(ApiResponse.success(this.aircraftSeatTemplateService.getTemplates()));
    }

    @PostMapping("/apply")
    public ResponseEntity<ApiResponse<List<CabinClassResponse>>> applyTemplate(
            @RequestHeader("X-User-Id") final UUID userId,
            @Valid @RequestBody final ApplySeatTemplateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(this.aircraftSeatTemplateService.applyTemplate(userId, request)));
    }
}
