package com.nitditto.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Gia hạn suất bay hằng đêm. An toàn khi chạy trên nhiều instance flight-ops: unique index
 * (schedule_id, departure_date_time) chặn suất trùng, nên chưa cần khoá phân tán.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "flight.schedule-renewal.enabled", havingValue = "true", matchIfMissing = true)
public class FlightScheduleRenewalJob {

  private final FlightScheduleRenewalService renewalService;

  @Scheduled(cron = "${flight.schedule-renewal.cron:0 30 2 * * *}")
  public void run() {
    try {
      final int generated = this.renewalService.renewAll();
      log.info("Flight schedule renewal finished: {} new flight instances", generated);
    } catch (final RuntimeException ex) {
      log.error("Flight schedule renewal failed: {}", ex.getMessage(), ex);
    }
  }
}
