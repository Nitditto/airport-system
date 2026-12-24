package com.nitditto.service;

import java.time.LocalDate;
import java.util.List;

/**
 * Tiền khách đã trả theo ngày tạo payment (múi giờ thống kê, cũ nhất trước, đủ mọi ngày). Gồm payment SUCCESS và
 * REFUNDED (đã thu rồi mới hoàn); không gồm DUPLICATE vì đó là khoản thu nhầm.
 */
public record PaymentStats(List<Day> daily) {

  public record Day(LocalDate date, double collected, long payments) {
  }
}
