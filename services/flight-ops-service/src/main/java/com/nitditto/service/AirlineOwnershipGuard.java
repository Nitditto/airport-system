package com.nitditto.service;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.payload.response.AirlineResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Hãng của owner cho thao tác ghi (cùng mẫu với guard ở seat/ancillary/pricing). */
@Component
@RequiredArgsConstructor
public class AirlineOwnershipGuard {

    private final AirlineClient airlineClient;

    /** Hãng bị cấm (BANNED) chỉ còn đọc. */
    public UUID writableAirlineIdOf(final UUID ownerId) {
        final AirlineResponse airline = this.airlineClient.getAirlineByOwner(ownerId).getData();
        if (airline == null) {
            throw new ResourceNotFoundException("Airline", "ownerId", ownerId);
        }
        // INACTIVE vẫn được ghi: hãng mới chờ duyệt cần dựng dữ liệu trước (enum chưa tách "chờ duyệt" / "tạm dừng").
        if (airline.getStatus() == AirlineStatus.BANNED) {
            throw new ForbiddenException("Airline is banned and can no longer be modified");
        }
        return airline.getId();
    }
}
