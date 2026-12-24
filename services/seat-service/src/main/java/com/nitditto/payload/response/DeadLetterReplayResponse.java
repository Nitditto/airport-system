package com.nitditto.payload.response;

/** {@code replayed}: số message đã gửi lại vào topic gốc; {@code remaining}: số còn lại trong DLT sau lần này. */
public record DeadLetterReplayResponse(String topic, int replayed, long remaining) {
}
