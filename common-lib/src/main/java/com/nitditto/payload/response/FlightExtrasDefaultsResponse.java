package com.nitditto.payload.response;

/** Số mục mới được gắn vào chuyến khi áp giá mặc định (mục đã có không tính). */
public record FlightExtrasDefaultsResponse(int meals, int ancillaries) {
}
