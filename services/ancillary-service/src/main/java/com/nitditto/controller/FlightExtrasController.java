package com.nitditto.controller;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightExtrasDefaultsResponse;
import com.nitditto.service.FlightExtrasService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/flight-extras")
@RequiredArgsConstructor
public class FlightExtrasController {

    private final FlightExtrasService flightExtrasService;

    @PostMapping("/flight/{flightId}/apply-defaults")
    public ResponseEntity<ApiResponse<FlightExtrasDefaultsResponse>> applyDefaults(
            @RequestHeader("X-User-Id") final UUID userId, @PathVariable final UUID flightId) {
        return ResponseEntity.ok(ApiResponse.success(this.flightExtrasService.applyDefaults(userId, flightId)));
    }
}
