package com.nitditto.payload.response;

/** {@code skipped}: mục bỏ qua vì chuyến đích đã có, hoặc máy bay đích không có hạng ghế của dịch vụ đó. */
public record FlightExtrasCopyResponse(int meals, int ancillaries, int skipped) {
}
