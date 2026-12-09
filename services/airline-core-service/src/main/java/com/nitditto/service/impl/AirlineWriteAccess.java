package com.nitditto.service.impl;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.model.Airline;

/** Hãng bị cấm (BANNED) chỉ còn đọc: owner không sửa được hồ sơ hãng hay đội bay. */
final class AirlineWriteAccess {

  private AirlineWriteAccess() {
  }

  static Airline requireWritable(final Airline airline) {
    // INACTIVE vẫn được ghi: hãng mới chờ duyệt cần dựng dữ liệu trước (enum chưa tách "chờ duyệt" / "tạm dừng").
    if (airline.getStatus() == AirlineStatus.BANNED) {
      throw new ForbiddenException("Airline is banned and can no longer be modified");
    }
    return airline;
  }
}
