package com.nitditto.payload.response;

import com.nitditto.enums.Gender;
import java.time.LocalDate;
import java.util.UUID;

public record SavedPassengerResponse(UUID id, String firstName, String lastName, LocalDate dateOfBirth,
    Gender gender, String nationality, String email, String phone) {
}
