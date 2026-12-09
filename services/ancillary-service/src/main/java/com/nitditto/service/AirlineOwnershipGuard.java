package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.CabinClassResponse;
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
    private final SeatClient seatClient;

    public UUID writableAirlineIdOf(final UUID ownerId) {
        final AirlineResponse airline = this.airlineClient.getAirlineByOwner(ownerId).getData();
        if (airline == null) {
            throw new ResourceNotFoundException("Airline", "ownerId", ownerId);
        }
        // INACTIVE vẫn được ghi: hãng chờ duyệt cần dựng dữ liệu trước.
        if (airline.getStatus() == AirlineStatus.BANNED) {
            throw new ForbiddenException("Airline is banned and can no longer be modified");
        }
        return airline.getId();
    }

    public void requireSameAirline(final UUID airlineId, final UUID recordAirlineId, final String resource,
            final UUID id) {
        if (!airlineId.equals(recordAirlineId)) {
            throw new ResourceNotFoundException(resource, "id", id);
        }
    }

    // Không biết hãng của chuyến (airline-core lỗi) thì từ chối.
    public FlightResponse requireFlightOwned(final UUID airlineId, final UUID flightId) {
        final FlightResponse flight = this.flightClient.getFlightById(flightId).getData();
        if (flight == null || flight.getAirline() == null || !airlineId.equals(flight.getAirline().getId())) {
            throw new ResourceNotFoundException("Flight", "id", flightId);
        }
        return flight;
    }

    // Hạng ghế phải thuộc máy bay của chuyến, không thì gắn được vào máy bay hãng khác.
    public void requireFlightCabinOwned(final UUID airlineId, final UUID flightId, final UUID cabinClassId) {
        final FlightResponse flight = this.requireFlightOwned(airlineId, flightId);
        final CabinClassResponse cabin = this.seatClient.getCabinClassById(cabinClassId).getData();
        if (cabin == null || flight.getAircraft() == null
                || !flight.getAircraft().getId().equals(cabin.getAircraftId())) {
            throw new ResourceNotFoundException("CabinClass", "id", cabinClassId);
        }
    }
}
