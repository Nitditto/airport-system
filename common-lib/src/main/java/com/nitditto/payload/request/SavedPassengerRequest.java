package com.nitditto.payload.request;

import com.nitditto.enums.Gender;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Email và SĐT để trống được; khi có thì cùng định dạng với {@link PassengerRequest}. */
public record SavedPassengerRequest(
    @NotBlank(message = "First name is required") @Size(max = 100) String firstName,
    @NotBlank(message = "Last name is required") @Size(max = 100) String lastName,
    @NotNull(message = "Date of birth is required") @Past(message = "Date of birth should be in past")
    LocalDate dateOfBirth,
    @NotNull(message = "Gender is required") Gender gender,
    @Size(max = 60) String nationality,
    @Email(message = "Email should be valid") @Size(max = 255) String email,
    @Pattern(regexp = "^$|^[0-9]{10}$", message = "Phone number must be a 10-digit number") String phone) {
}
