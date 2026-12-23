package com.nitditto.payload.response;

import java.util.List;

/** Mẫu sơ đồ ghế theo loại máy bay: owner chọn một mẫu để dựng luôn các hạng ghế và ghế của máy bay. */
public record AircraftSeatTemplateResponse(String code, String name, int totalSeats, List<Cabin> cabins) {

    /** Một khoang của mẫu: {@code layout} là số ghế mỗi nhóm, vd. "1-2-1" hoặc "3-3-3". */
    public record Cabin(String cabinClass, String layout, int rows, int seats) {
    }
}
