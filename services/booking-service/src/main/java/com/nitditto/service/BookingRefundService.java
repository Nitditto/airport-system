package com.nitditto.service;

import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.payload.dto.PaymentDTO;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Hoàn tiền khi huỷ một booking ĐÃ XÁC NHẬN: quyết định số tiền theo chính sách rồi nhờ payment-service ghi nhận và
 * thực hiện. Gọi TRƯỚC khi đổi trạng thái booking: nếu payment-service không ghi nhận được yêu cầu (lỗi/không phản hồi)
 * thì ném lỗi và booking giữ nguyên để người dùng thử lại; ghi nhận rồi mới huỷ nên yêu cầu hoàn tiền không bao giờ
 * bị mất. Yêu cầu hoàn là idempotent theo payment nên thử lại sau khi lỡ commit huỷ vẫn an toàn.
 *
 * <p>Không chạy trong transaction DB (gọi HTTP sang pricing/flight/payment).
 */
public interface BookingRefundService {

  /**
   * Kết quả hoàn tiền của một lần huỷ. {@code status} null = không có yêu cầu hoàn tiền (vé không đủ điều kiện hoặc
   * không có thanh toán); {@code amount} là số tiền đã yêu cầu hoàn.
   */
  record Outcome(Double amount, RefundStatus status, String note) {

    public static Outcome notApplicable() {
      return new Outcome(null, null, null);
    }
  }

  Outcome refundForCancellation(Booking booking, UUID requesterUserId);

  /**
   * Hoàn TOÀN BỘ số đã trả cho booking không thể thực hiện (thanh toán đến sau khi booking đã huỷ/hết hạn, hoặc ghế đã mất,
   * hoặc hãng huỷ chuyến). Trả kết quả để báo khách; {@link Outcome#notApplicable()} nếu không có gì để hoàn.
   * Không áp chính sách hoàn vé: lỗi không thuộc về khách. Idempotent theo payment (payment-service chỉ nhận một refund cho
   * mỗi payment); payment đã hoàn hoặc không phải SUCCESS thì bỏ qua. Lỗi gọi payment-service nổi lên để người gọi thử lại.
   */
  Outcome refundUnfulfillablePayment(UUID bookingId, String reason);

  /** Như trên nhưng dùng payment đã tải sẵn (từ {@link #findPayments}) để huỷ hàng loạt không phải tra từng booking. */
  Outcome refundUnfulfillablePayment(UUID bookingId, PaymentDTO payment, String reason);

  /** Tải payment của nhiều booking: chia lô 200 theo giới hạn batch của payment-service. Booking không có payment thì vắng mặt. */
  Map<UUID, PaymentDTO> findPayments(Collection<UUID> bookingIds);
}
