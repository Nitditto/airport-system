package com.nitditto.controller;

import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightExtrasCopyResponse;
import com.nitditto.payload.response.FlightExtrasDefaultsResponse;
import com.nitditto.service.FlightExtrasCopyService;
import com.nitditto.service.FlightExtrasService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/flight-extras")
@RequiredArgsConstructor
public class FlightExtrasController {

    private final FlightExtrasService flightExtrasService;
    private final FlightExtrasCopyService flightExtrasCopyService;

    @PostMapping("/copy")
    public ResponseEntity<ApiResponse<FlightExtrasCopyResponse>> copyExtras(
            @RequestHeader("X-User-Id") final UUID userId, @RequestBody @Valid final FlightCopyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(this.flightExtrasCopyService.copyExtras(userId, request)));
    }

    @PostMapping("/flight/{flightId}/apply-defaults")
    public ResponseEntity<ApiResponse<FlightExtrasDefaultsResponse>> applyDefaults(
            @RequestHeader("X-User-Id") final UUID userId, @PathVariable final UUID flightId) {
        return ResponseEntity.ok(ApiResponse.success(this.flightExtrasService.applyDefaults(userId, flightId)));
    }
}
