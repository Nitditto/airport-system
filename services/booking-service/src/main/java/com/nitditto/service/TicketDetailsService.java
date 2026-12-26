package com.nitditto.service;

import com.nitditto.model.Booking;
import com.nitditto.model.Passenger;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.payload.response.FlightInstanceResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface TicketDetailsService {
  /**
   * Dữ liệu tấm vé cho email xác nhận của các booking, mỗi loại dữ liệu một lời gọi batch (chia lô 200).
   * Service nào lỗi thì phần đó để trống thay vì chặn email.
   */
  Map<UUID, TicketDetails> load(List<Booking> bookings, Map<UUID, List<Passenger>> passengersByBookingId,
      Map<UUID, FlightInstanceResponse> flights);
}
