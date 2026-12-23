package com.nitditto.service;

import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.SeatType;
import com.nitditto.model.Seat;
import com.nitditto.model.SeatMap;

/**
 * Phụ thu chọn ghế = phụ thu theo loại ghế (cửa sổ, lối đi) + phụ thu hàng đầu giảm dần. Thuần tính toán, không IO.
 * Đây là phí chọn chỗ, không phải giá vé: giá vé theo hạng ghế nằm ở pricing-service.
 */
public final class SeatSurchargeRule {

  // Làm tròn về bội của 1.000đ để bảng giá không ra số lẻ (tiền là VND nguyên).
  private static final double STEP = 1000.0;

  private SeatSurchargeRule() {
  }

  public static boolean hasRule(final SeatMap seatMap) {
    return seatMap.getWindowSurcharge() != null || seatMap.getAisleSurcharge() != null || hasFrontRows(seatMap);
  }

  /**
   * Phụ thu để ghi vào ghế mẫu. null khi sơ đồ không khai quy tắc: ghế để trống và phụ thu mặc định theo loại ghế vẫn
   * được áp lúc sinh suất bay như trước.
   */
  public static Double forNewSeat(final SeatMap seatMap, final SeatType type, final int row,
      final SeatPricingProperties defaults) {
    if (!hasRule(seatMap)) {
      return null;
    }
    final double byType = switch (type == null ? SeatType.MIDDLE : type) {
      case WINDOW -> orDefault(seatMap.getWindowSurcharge(), defaults.defaultWindowSurcharge());
      case AISLE -> orDefault(seatMap.getAisleSurcharge(), defaults.defaultAisleSurcharge());
      default -> 0.0;
    };
    // Hàng đầu tính theo thứ tự trong khoang: khoang bắt đầu ở hàng 16 vẫn có "hàng thứ nhất".
    final int startRow = seatMap.getStartRow() != null ? seatMap.getStartRow() : 1;
    return byType + frontSurcharge(seatMap, row - startRow + 1);
  }

  /** Phụ thu thực tế của ghế mẫu khi sinh suất: giá riêng của ghế, nếu chưa có thì mặc định theo loại ghế. */
  public static double effective(final Seat seat, final SeatPricingProperties defaults) {
    if (seat.getPremiumSuperCharge() != null) {
      return seat.getPremiumSuperCharge();
    }
    if (seat.getSeatType() == SeatType.WINDOW) {
      return defaults.defaultWindowSurcharge();
    }
    return seat.getSeatType() == SeatType.AISLE ? defaults.defaultAisleSurcharge() : 0.0;
  }

  // Hàng 1 cao nhất, giảm đều tới hàng frontRows; ngoài nhóm là 0.
  static double frontSurcharge(final SeatMap seatMap, final int row) {
    if (!hasFrontRows(seatMap) || row < 1 || row > seatMap.getFrontRows()) {
      return 0.0;
    }
    final double raw = seatMap.getFrontRowSurcharge() * (seatMap.getFrontRows() - row + 1) / seatMap.getFrontRows();
    return Math.round(raw / STEP) * STEP;
  }

  private static boolean hasFrontRows(final SeatMap seatMap) {
    return seatMap.getFrontRows() != null && seatMap.getFrontRows() > 0 && seatMap.getFrontRowSurcharge() != null;
  }

  private static double orDefault(final Double value, final double fallback) {
    return value != null ? value : fallback;
  }
}
