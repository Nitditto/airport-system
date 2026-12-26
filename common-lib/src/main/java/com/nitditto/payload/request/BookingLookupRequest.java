package com.nitditto.payload.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BookingLookupRequest(
    @NotBlank(message = "Booking reference is required") @Size(max = 20) String bookingReference,
    @NotBlank(message = "Email is required") @Email(message = "Email is invalid") @Size(max = 255) String email) {
}
