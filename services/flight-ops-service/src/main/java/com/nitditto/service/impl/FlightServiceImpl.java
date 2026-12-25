package com.nitditto.service.impl;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.FlightStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FlightMapper;
import com.nitditto.model.Flight;
import com.nitditto.payload.request.FlightRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.repository.FlightRepository;
import com.nitditto.repository.FlightScheduleRepository;
import com.nitditto.service.AircraftInService;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FlightService;
import com.nitditto.service.integration.ReferenceData;
import com.nitditto.service.integration.ReferenceDataLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightServiceImpl implements FlightService {

    private final FlightRepository flightRepository;
    private final FlightScheduleRepository flightScheduleRepository;
    private final FlightInstanceRepository flightInstanceRepository;
    private final AirlineClient airlineClient;
    private final ReferenceDataLoader referenceDataLoader;
    private final AirlineOwnershipGuard ownershipGuard;

    @Transactional
    @Override
    public FlightResponse createFlight(final UUID userId, final FlightRequest flightRequest) {

        // todo: watch airlineId
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        if (this.flightRepository.existsByFlightNumber(flightRequest.getFlightNumber())) {
            throw new BusinessException("flight with already exist");
        }
        this.requireOwnAircraft(flightRequest.getAircraftId(), airlineId);
        final Flight flight = FlightMapper.toEntity(flightRequest);
        flight.setAirlineId(airlineId);
        final Flight savedFlight = this.flightRepository.save(flight);

        return this.convertToFLightResponse(savedFlight);
    }

    @Override
    public Page<FlightResponse> getFlightsByAirline(final UUID userId, final UUID departureAirportId,
                                                    final UUID arrivalAirportId, final Pageable pageable) {
        // todo: watch airlineId
        final AirlineResponse airlineResponse = this.airlineClient.getAirlineByOwner(userId).getData();
        final Page<Flight> page = this.flightRepository.findByAirlineId(airlineResponse.getId(),
                departureAirportId,
                arrivalAirportId,
                pageable);
        // Một lần nạp batch cho cả trang thay vì 4 lời gọi Feign mỗi chuyến (CLAUDE.md §7);
        // trang rỗng thì loader không gọi service nào.
        final ReferenceData referenceData = this.loadReferenceData(page.getContent());
        return page.map(flight -> toResponse(flight, referenceData));
    }

    @Override
    public FlightResponse getFlightById(final UUID id) {
        final Flight flight = this.flightRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", "id", id));

        return this.convertToFLightResponse(flight);
    }

    @Transactional
    @Override
    public FlightResponse updateFlight(final UUID userId, final UUID id, final FlightRequest flightRequest) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final Flight existingFlight = this.findOwnedFlight(airlineId, id);
        if (flightRequest.getAircraftId() != null
                && !flightRequest.getAircraftId().equals(existingFlight.getAircraftId())) {
            this.requireOwnAircraft(flightRequest.getAircraftId(), airlineId);
        }
        if (flightRequest.getFlightNumber() != null
                && this.flightRepository.existsByFlightNumberAndIdNot(flightRequest.getFlightNumber(), id)) {
            throw new BusinessException("flight with already exist");
        }

        FlightMapper.updateEntity(flightRequest, existingFlight);
        final Flight savedFlight = this.flightRepository.save(existingFlight);
        return this.convertToFLightResponse(savedFlight);
    }

    @Transactional
    @Override
    public FlightResponse changeStatus(final UUID userId, final UUID id, final FlightStatus flightStatus) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final Flight existingFlight = this.findOwnedFlight(airlineId, id);
        existingFlight.setStatus(flightStatus);
        final Flight updated = this.flightRepository.save(existingFlight);
        return this.convertToFLightResponse(updated);
    }

    @Transactional
    @Override
    public void deleteFlight(final UUID userId, final UUID id) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final Flight existingFlight = this.findOwnedFlight(airlineId, id);

        if (this.flightScheduleRepository.existsByFlightId(id)
                || this.flightInstanceRepository.existsByFlightId(id)) {
            throw new BusinessException("Cannot delete flight that still has schedules or instances");
        }

        this.flightRepository.delete(existingFlight);
    }

    // Chuyến của hãng khác trả 404 như không tồn tại: không để owner dò id của hãng khác.
    private Flight findOwnedFlight(final UUID airlineId, final UUID id) {
        return this.flightRepository.findByAirlineIdAndId(airlineId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", "id", id));
    }

    @Override
    public Map<UUID, FlightResponse> getFlightsByIds(final List<UUID> ids) {
        final List<Flight> flights = this.flightRepository.findAllById(ids.stream().distinct().toList());
        if (flights.isEmpty()) {
            return Map.of();
        }
        final ReferenceData referenceData = this.loadReferenceData(flights);
        final Map<UUID, FlightResponse> responseById = new HashMap<>();
        for (final Flight flight : flights) {
            responseById.put(flight.getId(), toResponse(flight, referenceData));
        }
        return responseById;
    }

    private void requireOwnAircraft(final UUID aircraftId, final UUID airlineId) {
        final AircraftResponse aircraft = this.airlineClient.getAircraftById(aircraftId).getData();
        if (aircraft == null || !airlineId.equals(aircraft.getAirlineId())) {
            throw new ResourceNotFoundException("Aircraft", "id", aircraftId);
        }
        AircraftInService.require(aircraft);
    }

    private FlightResponse convertToFLightResponse(final Flight flight) {
        return toResponse(flight, this.loadReferenceData(List.of(flight)));
    }

    private ReferenceData loadReferenceData(final List<Flight> flights) {
        final List<UUID> airlineIds = new ArrayList<>(flights.size());
        final List<UUID> aircraftIds = new ArrayList<>(flights.size());
        final List<UUID> airportIds = new ArrayList<>(flights.size() * 2);
        for (final Flight flight : flights) {
            airlineIds.add(flight.getAirlineId());
            aircraftIds.add(flight.getAircraftId());
            airportIds.add(flight.getDepartureAirportId());
            airportIds.add(flight.getArrivalAirportId());
        }
        return this.referenceDataLoader.load(airlineIds, aircraftIds, airportIds);
    }

    private static FlightResponse toResponse(final Flight flight, final ReferenceData referenceData) {
        return FlightMapper.toResponse(flight,
                referenceData.aircraft(flight.getAircraftId()),
                referenceData.airline(flight.getAirlineId()),
                referenceData.airport(flight.getDepartureAirportId()),
                referenceData.airport(flight.getArrivalAirportId()));
    }
}
