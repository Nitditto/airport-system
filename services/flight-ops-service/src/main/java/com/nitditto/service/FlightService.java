package com.nitditto.service;

import com.nitditto.enums.FlightStatus;
import com.nitditto.payload.request.FlightRequest;
import com.nitditto.payload.response.FlightResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface FlightService {

  FlightResponse createFlight(UUID userId, FlightRequest flightRequest);

  Page<FlightResponse> getFlightsByAirline(UUID userId, UUID departureAirportId,
      UUID arrivalAirportId, Pageable pageable);

  FlightResponse getFlightById(UUID id);

  Map<UUID, FlightResponse> getFlightsByIds(List<UUID> ids);

  FlightResponse updateFlight(UUID userId, UUID id, FlightRequest flightRequest);

  FlightResponse changeStatus(UUID userId, UUID id, FlightStatus flightStatus);

  void deleteFlight(UUID userId, UUID id);
}
