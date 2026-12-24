package com.nitditto.service;

import com.nitditto.payload.response.AirlineReportRow;
import java.time.LocalDate;
import java.util.List;

public interface BookingReportService {

  /** Booking tạo từ {@code from} tới hết {@code to} (ngày theo múi giờ thống kê), tối đa 92 ngày; tiền thu nhiều trước. */
  List<AirlineReportRow> byAirline(LocalDate from, LocalDate to);
}
