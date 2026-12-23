package com.nitditto.service;

public interface FlightScheduleRenewalService {

  /** Gia hạn suất bay cho mọi lịch bật tự gia hạn của các hãng đang ACTIVE; trả tổng số suất mới sinh. */
  int renewAll();
}
