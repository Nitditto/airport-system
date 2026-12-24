package com.nitditto.service;

public interface PaymentStatsService {

  /** {@code days} ngày gần nhất tính cả hôm nay, 1 đến 90. */
  PaymentStats stats(int days);
}
