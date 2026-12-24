package com.nitditto.payload.response;

import java.util.UUID;

/**
 * Một hãng trong báo cáo: booking tạo trong khoảng ngày, đếm theo trạng thái hiện tại. {@code collected}: VND khách đã
 * trả cho các booking đó (payment SUCCESS hoặc REFUNDED, gồm cả khoản sau đó được hoàn).
 */
public record AirlineReportRow(UUID airlineId, String airlineCode, String airlineName, long bookings, long confirmed,
    long cancelled, long expired, long pending, double collected) {
}
