package com.nitditto.client;

import com.nitditto.enums.CabinClassType;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "seat-service")
public interface SeatClient {

    @GetMapping("/api/cabin-classes/{id}")
    ApiResponse<CabinClassResponse> getCabinClassById(@PathVariable("id") UUID id);

    @GetMapping("/api/cabin-classes/aircraft/{id}")
    ApiResponse<List<CabinClassResponse>> getCabinClassesByAircraftId(@PathVariable("id") UUID id);

    @PostMapping("/api/cabin-classes/batch-by-aircraft-ids")
    ApiResponse<Map<UUID, CabinClassResponse>> getBookableByAircraftIds(
            @RequestParam("cabinClass") CabinClassType cabinClass, @RequestBody List<UUID> aircraftIds);
}
