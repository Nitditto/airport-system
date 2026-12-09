package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.response.AirlineResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AirlineOwnershipGuard {

    private final AirlineClient airlineClient;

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
}
