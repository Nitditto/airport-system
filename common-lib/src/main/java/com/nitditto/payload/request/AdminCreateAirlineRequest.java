package com.nitditto.payload.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AdminCreateAirlineRequest(
        @NotNull(message = "OwnerId is required") UUID ownerId,
        @NotNull(message = "Airline is required") @Valid AirlineRequest airline) {
}
