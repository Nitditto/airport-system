package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.Ticket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Điều kiện đổi ghế, kiểm lúc khách yêu cầu và lại lúc thanh toán phần chênh xong (đơn có thể đã đổi trong lúc chờ). */
final class SeatChangeRules {

  private SeatChangeRules() {
  }

  static void requireChangeable(final Booking booking, final List<Ticket> tickets, final UUID from, final UUID to) {
    if (booking.getBookingStatus() != BookingStatus.CONFIRMED) {
      throw new BusinessException("Only confirmed bookings can change seats");
    }
    final List<UUID> seats = booking.getSeatInstanceIds() == null ? List.of() : booking.getSeatInstanceIds();
    if (!seats.contains(from)) {
      throw new BusinessException("The current seat does not belong to this booking");
    }
    if (seats.contains(to)) {
      throw new BusinessException("The new seat is already part of this booking");
    }
    for (final Ticket ticket : tickets) {
      if (ticket.getTicketStatus() != TicketStatus.BOOKED) {
        throw new BusinessException("Seats cannot be changed after check-in");
      }
    }
  }

  /** Đổi ghế trong booking và trên vé đang giữ ghế cũ; trả các vé đã sửa để lưu. */
  static List<Ticket> swap(final Booking booking, final List<Ticket> tickets, final UUID from, final UUID to) {
    final List<UUID> seats = new ArrayList<>(booking.getSeatInstanceIds());
    seats.set(seats.indexOf(from), to);
    booking.setSeatInstanceIds(seats);
    final List<Ticket> changed = tickets.stream().filter(t -> from.equals(t.getSeatInstanceId())).toList();
    changed.forEach(t -> t.setSeatInstanceId(to));
    return changed;
  }
}
