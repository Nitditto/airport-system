package com.nitditto.client;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightResponse;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "flight-ops-service")
public interface FlightClient {

    @GetMapping("/api/flights/{id}")
    ApiResponse<FlightResponse> getFlightById(@PathVariable("id") UUID id);
}
