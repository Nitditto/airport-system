package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.AircraftResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Kiểm quyền sở hữu của owner trên dữ liệu ghế. Bản ghi của hãng khác trả 404 như không tồn tại,
 * để owner không dò được id của hãng khác.
 */
@Component
@RequiredArgsConstructor
public class AirlineOwnershipGuard {

    private final AirlineClient airlineClient;

    public UUID writableAirlineIdOf(final UUID ownerId) {
        final AirlineResponse airline = this.airlineClient.getAirlineByOwner(ownerId).getData();
        if (airline == null) {
            throw new ResourceNotFoundException("Airline", "ownerId", ownerId);
        }
        if (airline.getStatus() == null || !airline.getStatus().canWrite()) {
            throw new ForbiddenException("Airline is " + airline.getStatus() + " and cannot be modified");
        }
        return airline.getId();
    }

    public void requireAircraftOwned(final UUID airlineId, final UUID aircraftId) {
        final AircraftResponse aircraft = this.airlineClient.getAircraftById(aircraftId).getData();
        if (aircraft == null || !airlineId.equals(aircraft.getAirlineId())) {
            throw new ResourceNotFoundException("Aircraft", "id", aircraftId);
        }
    }

    public void requireSameAirline(final UUID airlineId, final UUID recordAirlineId, final String resource,
            final UUID id) {
        if (!airlineId.equals(recordAirlineId)) {
            throw new ResourceNotFoundException(resource, "id", id);
        }
    }
}
