package com.nitditto.service;

import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.TicketResponse;
import java.util.UUID;

public interface TicketCheckInService {

  /** Khách tự check-in mọi vé còn BOOKED của booking, trong khung 24 giờ đến 1 giờ trước giờ bay. */
  BookingResponse checkInOnline(UUID bookingId, UUID userId);

  /** Owner check-in một vé tại quầy, từ 24 giờ trước tới giờ bay. Gọi lại trên vé đã check-in không đổi gì. */
  TicketResponse checkInAtCounter(UUID ticketId, UUID ownerUserId);

  /** Owner xác nhận hành khách đã lên máy bay; vé phải đã check-in. */
  TicketResponse board(UUID ticketId, UUID ownerUserId);
}
