package com.nitditto.service;

import com.nitditto.payload.response.AirlineReportRow;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface BookingReportService {

  /** Booking tạo từ {@code from} tới hết {@code to} (ngày theo múi giờ thống kê), tối đa 92 ngày; tiền thu nhiều trước. */
  List<AirlineReportRow> byAirline(LocalDate from, LocalDate to);

  /** Như {@link #byAirline} nhưng chỉ hãng của owner gọi; khoảng không có booking vẫn trả một dòng toàn số 0. */
  AirlineReportRow forOwner(UUID ownerId, LocalDate from, LocalDate to);
}
