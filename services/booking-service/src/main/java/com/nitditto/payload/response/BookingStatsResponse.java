package com.nitditto.payload.response;

import com.nitditto.enums.BookingStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * {@code byStatus}: mọi booking theo trạng thái hiện tại. {@code daily}: booking tạo trong từng ngày (theo múi giờ
 * thống kê, cũ nhất trước, đủ mọi ngày kể cả ngày 0 booking), đếm theo trạng thái hiện tại của chúng.
 */
public record BookingStatsResponse(Map<BookingStatus, Long> byStatus, List<Day> daily) {

  public record Day(LocalDate date, Map<BookingStatus, Long> created) {
  }
}
