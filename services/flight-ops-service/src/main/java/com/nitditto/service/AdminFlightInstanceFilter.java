package com.nitditto.service;

import com.nitditto.enums.FlightStatus;
import java.time.LocalDate;
import java.util.UUID;

/** Bộ lọc admin; mọi trường có thể null. {@code from}/{@code to} là ngày khởi hành theo giờ địa phương, gồm cả hai đầu. */
public record AdminFlightInstanceFilter(UUID airlineId, UUID departureAirportId, UUID arrivalAirportId,
    FlightStatus status, LocalDate from, LocalDate to) {
}
