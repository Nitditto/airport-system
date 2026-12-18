package com.nitditto.event;

import java.util.Set;
import java.util.UUID;

/** Domain event nội bộ: bộ đếm ghế đã bán của các chuyến này vừa đổi (trong transaction chưa commit). */
public record SeatInventoryChanged(Set<UUID> flightInstanceIds) {
}
