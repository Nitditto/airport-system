package com.nitditto.client;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "flight-ops-service")
public interface FlightClient {

    @GetMapping("/api/flights/{id}")
    ApiResponse<FlightResponse> getFlightById(@PathVariable("id") UUID id);

    @PostMapping("/api/flights/batch-by-ids")
    ApiResponse<Map<UUID, FlightResponse>> getFlightsByIds(@RequestBody List<UUID> ids);
}
