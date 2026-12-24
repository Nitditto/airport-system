package com.nitditto.service;

import com.nitditto.payload.response.BookingStatsResponse;

public interface BookingStatsService {

  /** {@code days} ngày gần nhất tính cả hôm nay, 1 đến 90. */
  BookingStatsResponse stats(int days);
}
