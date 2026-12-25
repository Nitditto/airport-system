package com.nitditto.service;

import com.nitditto.payload.event.FlightInstanceRescheduledEvent;

/** Hãng đổi giờ khởi hành: xếp một email giờ mới vào outbox cho mỗi booking đã xác nhận của chuyến. */
public interface FlightRescheduleService {

  /** Idempotent theo {@code eventId}: nhận lại cùng event không xếp email lần hai. */
  void notifyConfirmedBookings(FlightInstanceRescheduledEvent event);
}
