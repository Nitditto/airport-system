-- =============================================================================
-- Index cho admin xem booking toàn hệ thống, mới nhất trước (GET /api/admin/bookings).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Idempotent (MySQL không có CREATE INDEX IF NOT EXISTS nên kiểm
-- information_schema trước).
-- =============================================================================
USE airline_booking;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bookings' AND INDEX_NAME = 'idx_booking_created_at') = 0,
    'CREATE INDEX idx_booking_created_at ON bookings (created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
