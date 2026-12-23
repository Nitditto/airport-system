package com.nitditto.enums;

public enum AirlineStatus {
  /** Mới tạo, chờ admin duyệt: được dựng dữ liệu nhưng chưa hiện công khai. */
  PENDING,
  ACTIVE,
  /** Admin tạm dừng: chỉ còn đọc. */
  SUSPENDED,
  BANNED;

  /** Hãng bị khoá: chuyến không hiện ở tìm kiếm và không nhận đặt chỗ mới. */
  public boolean isLocked() {
    return this == SUSPENDED || this == BANNED;
  }

  public boolean canWrite() {
    return this == PENDING || this == ACTIVE;
  }
}
