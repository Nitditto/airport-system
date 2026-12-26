package com.nitditto.service;

import java.util.Optional;
import java.util.UUID;

public interface SeatChangeSettlementService {

  /**
   * Thanh toán thành công cho {@code paymentTargetId}: nếu đó là đơn đổi ghế thì đổi ghế (hoặc hoàn tiền khi không đổi
   * được) và trả id booking; rỗng nếu id không phải đơn đổi ghế. Idempotent.
   */
  Optional<UUID> settleIfSeatChange(UUID paymentTargetId);
}
