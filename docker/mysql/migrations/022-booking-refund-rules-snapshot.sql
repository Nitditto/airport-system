-- =============================================================================
-- Ba cột chốt luật hoàn của fare lúc đặt (fix/booking-refund-rules-snapshot): owner sửa/xoá fare sau đó
-- không đổi quyền hoàn của booking đã đặt. Booking cũ để NULL và vẫn đọc luật hiện tại từ pricing-service.
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm các cột này, DB tạo mới không cần chạy. Idempotent (kiểm information_schema).
-- =============================================================================
USE airline_booking;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bookings' AND COLUMN_NAME = 'fare_refundable') = 0,
    'ALTER TABLE bookings ADD COLUMN fare_refundable BIT(1) NULL, ADD COLUMN fare_cancellation_fee DOUBLE NULL, ADD COLUMN fare_refund_deadline_days INT NULL',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
