package com.nitditto.service;

import com.nitditto.enums.AircraftStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.AircraftResponse;

/** Máy bay chỉ được gán vào chuyến và sinh suất mới khi đang ACTIVE (không bảo dưỡng, ngừng hay thanh lý). */
public final class AircraftInService {

  private AircraftInService() {
  }

  public static void require(final AircraftResponse aircraft) {
    // Máy bay tạo trước khi có cột status coi như đang hoạt động.
    if (aircraft.getStatus() != null && aircraft.getStatus() != AircraftStatus.ACTIVE) {
      throw new BusinessException("Aircraft " + aircraft.getCode() + " is "
          + aircraft.getStatus() + "; it cannot take new flights");
    }
    // Máy bay tạo trước khi bắt buộc khai ghế: chặn ở đây để không sinh chuyến không ai tìm thấy.
    if (aircraft.getTotalSeats() != null && aircraft.getTotalSeats() == 0) {
      throw new BusinessException("Aircraft " + aircraft.getCode()
          + " has no seats declared for any cabin class; edit the aircraft first");
    }
  }
}
