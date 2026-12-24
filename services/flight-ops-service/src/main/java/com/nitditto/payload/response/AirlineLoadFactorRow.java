package com.nitditto.payload.response;

import java.util.UUID;

/** Chuyến (không huỷ) cất cánh trong khoảng ngày của một hãng: tổng ghế và số ghế đã bán. */
public record AirlineLoadFactorRow(UUID airlineId, String airlineCode, String airlineName, long flights, long seats,
    long sold) {
}
