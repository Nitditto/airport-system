package com.nitditto.service;

import java.util.UUID;

/**
 * Huỷ mọi booking còn mở (PENDING/CONFIRMED) của một chuyến bị hãng huỷ. Booking đã thanh toán được hoàn TOÀN BỘ số
 * đã trả (lỗi không thuộc về khách, không áp chính sách hoàn vé), ghế được nhả, khách nhận email huỷ.
 *
 * <p>Không chạy trong transaction: gọi HTTP sang payment/seat. Mỗi booking có transaction ghi riêng, nên một booking
 * lỗi không chặn các booking khác.
 */
public interface FlightCancellationService {

  /** Ghi nhận chuyến cần dọn (idempotent); chuyến đã dọn xong mà nhận lại event thì đánh dấu dọn lại. */
  void register(UUID flightInstanceId);

  /** Huỷ + hoàn tiền các booking mở của chuyến; true nếu không booking nào lỗi (chuyến được đánh dấu xong). */
  boolean process(UUID flightInstanceId);

  /** Làm tiếp các chuyến còn dở (dùng cho job quét); trả số chuyến đã xong. */
  int retryPending(int batchSize);
}
