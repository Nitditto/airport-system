package com.nitditto.payload.response;

/** {@code skipped}: cặp (chuyến đích, giá vé) bỏ qua vì máy bay không có hạng ghế đó hoặc đã có giá vé cùng tên. */
public record FareCopyResponse(int created, int skipped) {
}
