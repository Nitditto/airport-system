package com.nitditto.payload.request;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ApplySeatTemplateRequest(
        @NotNull(message = "AircraftId is required") UUID aircraftId,
        @NotBlank(message = "Template code is required") String templateCode) {
}
