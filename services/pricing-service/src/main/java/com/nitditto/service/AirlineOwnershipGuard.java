package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Fare;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.FareRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Kiểm quyền sở hữu của owner trên giá vé. Giá vé không lưu airlineId: sở hữu suy từ chuyến (flight-ops).
 * Bản ghi của hãng khác trả 404 như không tồn tại, để owner không dò được id của hãng khác.
 */
@Component
@RequiredArgsConstructor
public class AirlineOwnershipGuard {

    private final AirlineClient airlineClient;
    private final FlightClient flightClient;
    private final FareRepository fareRepository;

    public UUID airlineIdOf(final UUID ownerId) {
        return this.airlineClient.getAirlineByOwner(ownerId).getData().getId();
    }

    // Không xác định được hãng của chuyến (vd. airline-core lỗi nên flight-ops trả airline null) thì từ chối.
    public void requireFlightOwned(final UUID airlineId, final UUID flightId) {
        final FlightResponse flight = this.flightClient.getFlightById(flightId).getData();
        if (flight == null || flight.getAirline() == null || !airlineId.equals(flight.getAirline().getId())) {
            throw new ResourceNotFoundException("Flight", "id", flightId);
        }
    }

    public Fare findOwnedFare(final UUID airlineId, final UUID fareId) {
        final Fare fare = this.fareRepository.findById(fareId)
                .orElseThrow(() -> new ResourceNotFoundException("Fare", "id", fareId));
        try {
            this.requireFlightOwned(airlineId, fare.getFlightId());
        } catch (final ResourceNotFoundException ex) {
            throw new ResourceNotFoundException("Fare", "id", fareId);
        }
        return fare;
    }
}
