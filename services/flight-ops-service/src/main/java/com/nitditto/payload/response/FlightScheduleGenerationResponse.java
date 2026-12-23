package com.nitditto.payload.response;

import java.time.LocalDate;

/**
 * Kết quả một lần sinh suất bay: số suất mới, ngày xa nhất đã có đủ suất bay, và hasMore = còn thiếu do chạm trần
 * số suất mỗi lần (lần sau sẽ sinh tiếp).
 */
public record FlightScheduleGenerationResponse(int generated, LocalDate generatedUntil, boolean hasMore) {
}
