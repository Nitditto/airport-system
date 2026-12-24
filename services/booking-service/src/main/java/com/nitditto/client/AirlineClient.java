package com.nitditto.client;

import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@FeignClient(name = "airline-core-service")
public interface AirlineClient {
    @GetMapping("/internal/airlines/locked-ids")
    ApiResponse<List<UUID>> getLockedAirlineIds();

    @GetMapping("/api/airlines/admin")
    ApiResponse<AirlineResponse> getAirlineByOwner(
            @RequestHeader("X-User-Id") final UUID userId);

    @PostMapping("/api/airlines/batch-by-ids")
    ApiResponse<Map<UUID, AirlineResponse>> getAirlinesByIds(@RequestBody List<UUID> ids);
}
