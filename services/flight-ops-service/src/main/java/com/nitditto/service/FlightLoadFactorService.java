package com.nitditto.service;

import com.nitditto.payload.response.AirlineLoadFactorRow;
import java.time.LocalDate;
import java.util.List;

public interface FlightLoadFactorService {

  /** Chuyến cất cánh từ {@code from} tới hết {@code to} (giờ địa phương của chuyến), tối đa 92 ngày; nhiều ghế trước. */
  List<AirlineLoadFactorRow> byAirline(LocalDate from, LocalDate to);
}
