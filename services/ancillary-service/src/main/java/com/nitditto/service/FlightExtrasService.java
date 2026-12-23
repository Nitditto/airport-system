package com.nitditto.service;

import com.nitditto.payload.response.FlightExtrasDefaultsResponse;
import java.util.UUID;

public interface FlightExtrasService {

    /**
     * Gắn suất ăn và dịch vụ của hãng vào chuyến theo giá mặc định. Mục đã có trên chuyến giữ nguyên
     * (không ghi đè giá owner đã chỉnh), nên gọi lại nhiều lần không sinh trùng.
     */
    FlightExtrasDefaultsResponse applyDefaults(UUID userId, UUID flightId);
}
