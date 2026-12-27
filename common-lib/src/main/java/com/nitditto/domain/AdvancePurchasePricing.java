package com.nitditto.domain;

import com.nitditto.payload.response.FareResponse;
import java.time.Duration;
import java.time.Instant;

/**
 * Giá đặt sớm: giá cơ bản nhân hệ số theo số ngày còn lại tới giờ khởi hành (đặt càng sớm càng rẻ, sát ngày đắt hơn).
 * Thuế/phí và phí hãng giữ nguyên. Phần chênh làm tròn tới 1.000đ. Tìm chuyến (flight-ops) và tính tiền booking
 * (booking-service) cùng gọi lớp này để giá hiển thị khớp số tiền phải trả.
 */
public final class AdvancePurchasePricing {

  private static final double ROUNDING = 1_000.0;

  private AdvancePurchasePricing() {
  }

  // shortcut: bậc giá cố định cho mọi hãng; chuyển thành cấu hình theo hãng khi owner cần tự đặt.
  static double multiplier(final long daysBefore) {
    if (daysBefore >= 60) {
      return 0.75;
    }
    if (daysBefore >= 30) {
      return 0.85;
    }
    if (daysBefore >= 14) {
      return 0.95;
    }
    if (daysBefore >= 7) {
      return 1.0;
    }
    if (daysBefore >= 3) {
      return 1.15;
    }
    return 1.3;
  }

  /** Bản sao fare với {@code totalPrice} đã điều chỉnh; fare thiếu giá hoặc thiếu giờ bay thì trả nguyên. */
  public static FareResponse applyTo(final FareResponse fare, final Instant departure, final Instant now) {
    if (fare == null || departure == null || fare.getTotalPrice() == null || fare.getBaseFare() == null) {
      return fare;
    }
    final long daysBefore = Math.max(0, Duration.between(now, departure).toDays());
    final double delta = Math.round(fare.getBaseFare() * (multiplier(daysBefore) - 1) / ROUNDING) * ROUNDING;
    return delta == 0 ? fare : fare.toBuilder().totalPrice(fare.getTotalPrice() + delta).build();
  }
}
