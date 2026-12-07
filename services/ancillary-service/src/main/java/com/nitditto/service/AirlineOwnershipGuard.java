package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.response.FlightResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Kiểm quyền sở hữu của owner trên dịch vụ bổ trợ. Bản ghi của hãng khác trả 404 như không tồn tại,
 * để owner không dò được id của hãng khác.
 */
@Component
@RequiredArgsConstructor
public class AirlineOwnershipGuard {

    private final AirlineClient airlineClient;
    private final FlightClient flightClient;

    public UUID airlineIdOf(final UUID ownerId) {
        return this.airlineClient.getAirlineByOwner(ownerId).getData().getId();
    }

    public void requireSameAirline(final UUID airlineId, final UUID recordAirlineId, final String resource,
            final UUID id) {
        if (!airlineId.equals(recordAirlineId)) {
            throw new ResourceNotFoundException(resource, "id", id);
        }
    }

    // Không xác định được hãng của chuyến (vd. airline-core lỗi nên flight-ops trả airline null) thì từ chối:
    // gắn nhầm dịch vụ vào chuyến hãng khác là bán hàng dưới tên hãng khác.
    public void requireFlightOwned(final UUID airlineId, final UUID flightId) {
        final FlightResponse flight = this.flightClient.getFlightById(flightId).getData();
        if (flight == null || flight.getAirline() == null || !airlineId.equals(flight.getAirline().getId())) {
            throw new ResourceNotFoundException("Flight", "id", flightId);
        }
    }
}
