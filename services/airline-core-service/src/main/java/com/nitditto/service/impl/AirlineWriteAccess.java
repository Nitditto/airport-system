package com.nitditto.service.impl;

import com.nitditto.exception.ForbiddenException;
import com.nitditto.model.Airline;

/** Hãng SUSPENDED/BANNED chỉ còn đọc: owner không sửa được hồ sơ hãng hay đội bay. */
final class AirlineWriteAccess {

  private AirlineWriteAccess() {
  }

  static Airline requireWritable(final Airline airline) {
    if (airline.getStatus() == null || !airline.getStatus().canWrite()) {
      throw new ForbiddenException("Airline is " + airline.getStatus() + " and cannot be modified");
    }
    return airline;
  }
}
