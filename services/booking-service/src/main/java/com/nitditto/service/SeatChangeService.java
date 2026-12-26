package com.nitditto.service;

import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.response.BookingResponse;
import java.util.UUID;

public interface SeatChangeService {

  /** Chỉ đổi miễn phí: ghế mới không có phụ thu cao hơn ghế cũ; phần chênh khi ghế mới rẻ hơn không được hoàn. */
  BookingResponse changeSeat(UUID bookingId, UUID userId, SeatChangeRequest request);
}
