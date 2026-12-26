package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BookingLookupViewRequest(@NotBlank(message = "Token is required") @Size(max = 100) String token) {
}
