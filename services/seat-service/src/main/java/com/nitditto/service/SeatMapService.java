package com.nitditto.service;

import java.util.UUID;

import com.nitditto.payload.request.SeatMapRequest;
import com.nitditto.payload.response.SeatMapResponse;

public interface SeatMapService {
    SeatMapResponse createSeatMap(UUID userId, SeatMapRequest seatMapRequest);

    SeatMapResponse getSeatMapById(UUID seatMapId);

    SeatMapResponse getSeatMapByCabinClassId(UUID cabinClassId);

    SeatMapResponse updateSeatMap(UUID userId, UUID seatMapId, SeatMapRequest seatMapRequest);

    void deleteSeatMap(UUID userId, UUID seatMapId);

    /** Áp bảng phụ thu hiện tại của sơ đồ ghế cho các ghế còn trống của suất bay đã sinh. Trả về số ghế đã đổi giá. */
    int applyPricingToAvailableInstances(UUID userId, UUID seatMapId);

}
