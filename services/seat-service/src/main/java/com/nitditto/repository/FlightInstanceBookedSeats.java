package com.nitditto.repository;

import java.util.UUID;

/** Projection của {@link FlightInstanceCabinRepository#sumBookedSeatsByFlightInstanceIds}. */
public record FlightInstanceBookedSeats(UUID flightInstanceId, Long bookedSeats) {
}
