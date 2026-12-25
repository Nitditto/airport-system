package com.nitditto.service;

import com.nitditto.payload.response.AirlineLoadFactorRow;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface FlightLoadFactorService {

  /** Chuyến cất cánh từ {@code from} tới hết {@code to} (giờ địa phương của chuyến), tối đa 92 ngày; nhiều ghế trước. */
  List<AirlineLoadFactorRow> byAirline(LocalDate from, LocalDate to);

  /** Như {@link #byAirline} nhưng chỉ hãng của owner gọi; khoảng không có chuyến vẫn trả một dòng toàn số 0. */
  AirlineLoadFactorRow forOwner(UUID ownerId, LocalDate from, LocalDate to);
}
