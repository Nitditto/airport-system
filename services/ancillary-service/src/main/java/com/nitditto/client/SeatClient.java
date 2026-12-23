package com.nitditto.client;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "seat-service")
public interface SeatClient {

    @GetMapping("/api/cabin-classes/{id}")
    ApiResponse<CabinClassResponse> getCabinClassById(@PathVariable("id") UUID id);

    @GetMapping("/api/cabin-classes/aircraft/{id}")
    ApiResponse<java.util.List<CabinClassResponse>> getCabinClassesByAircraftId(@PathVariable("id") UUID id);
}
