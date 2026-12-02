package com.nitditto.service;

import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;

public interface NotificationService {

  /** Gửi email cho một event booking; cùng {@code eventId} đã gửi thành công thì không gửi lại. */
  void notifyBooking(BookingReservationEvent event, NotificationType type);
}
