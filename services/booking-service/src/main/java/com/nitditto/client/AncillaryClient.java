package com.nitditto.client;

import java.util.List;
import java.util.UUID;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightCabinAncillaryResponse;
import com.nitditto.payload.response.FlightMealResponse;

@FeignClient(name = "ancillary-service")
public interface AncillaryClient {

  @PostMapping("/api/flight-cabin-ancillaries/price/total")
  ApiResponse<Double> calculateAncillariesPrice(@RequestBody final List<UUID> flightCabinAncillaryIds);

  @PostMapping("/api/flight-meals/batch-by-ids")
  ApiResponse<List<FlightMealResponse>> getFlightMealsByIds(@RequestBody final List<UUID> ids);

  @PostMapping("/api/flight-cabin-ancillaries/batch-by-ids")
  ApiResponse<List<FlightCabinAncillaryResponse>> getFlightCabinAncillariesByIds(@RequestBody final List<UUID> ids);

  @PostMapping("/api/flight-meals/calculate-price")
  ApiResponse<Double> calculateMealPrice(@RequestBody final List<UUID> flightMealIds);
}
