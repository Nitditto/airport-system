package com.nitditto.enums;

public enum AirlineStatus {
  /** Mới tạo, chờ admin duyệt: được dựng dữ liệu nhưng chưa hiện công khai. */
  PENDING,
  ACTIVE,
  /** Admin tạm dừng: chỉ còn đọc. */
  SUSPENDED,
  BANNED;

  public boolean canWrite() {
    return this == PENDING || this == ACTIVE;
  }
}
