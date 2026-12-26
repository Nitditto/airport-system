package com.nitditto.service;

import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingLookupRequestedEvent;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.PasswordResetRequestedEvent;

public interface NotificationService {

  /** Gửi email cho một event booking; cùng {@code eventId} đã gửi thành công thì không gửi lại. */
  void notifyBooking(BookingReservationEvent event, NotificationType type);

  /** Gửi link đặt lại mật khẩu; link đã hết hạn thì bỏ qua (người dùng xin link mới). */
  void notifyPasswordReset(PasswordResetRequestedEvent event);

  void notifyBookingLookup(BookingLookupRequestedEvent event);
}
