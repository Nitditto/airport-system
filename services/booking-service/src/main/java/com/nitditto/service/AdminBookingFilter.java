package com.nitditto.service;

import com.nitditto.enums.BookingStatus;
import java.time.Instant;
import java.util.UUID;

/** Bộ lọc danh sách booking của admin; null = không lọc. {@code from} tính cả, {@code to} không tính. */
public record AdminBookingFilter(String search, UUID userId, UUID airlineId, UUID flightInstanceId,
    BookingStatus status, Instant from, Instant to) {
}
