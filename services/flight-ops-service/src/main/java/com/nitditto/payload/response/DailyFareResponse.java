package com.nitditto.payload.response;

import java.time.LocalDate;

/** Giá thấp nhất cho một khách (đã gồm thuế phí và giá đặt sớm) của các chuyến còn chỗ trong một ngày. */
public record DailyFareResponse(LocalDate date, Double lowestPrice) {
}
