package com.nitditto.service;

import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.response.SeatChangeResponse;
import java.util.UUID;

public interface SeatChangeService {

  /**
   * Ghế mới không đắt hơn: đổi ngay (phần chênh khi rẻ hơn không hoàn). Đắt hơn: giữ ghế mới, tạo đơn đổi ghế và link
   * thanh toán phần chênh; ghế chỉ đổi khi thanh toán xong ({@link SeatChangeSettlementService}).
   */
  SeatChangeResponse changeSeat(UUID bookingId, UUID userId, SeatChangeRequest request);
}
