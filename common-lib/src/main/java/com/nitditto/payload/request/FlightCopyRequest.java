package com.nitditto.payload.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record FlightCopyRequest(
    @NotNull(message = "Source flight is required") UUID sourceFlightId,
    @NotEmpty(message = "Choose at least one target flight")
    @Size(max = 200, message = "At most 200 target flights per copy") List<@NotNull UUID> targetFlightIds) {
}
