-- =============================================================================
-- Index (booking_id, created_at) trên booking_outbox: dòng thời gian của một booking trong trang admin đọc mọi dòng
-- outbox của booking đó theo thứ tự thời gian (feature/admin-booking-timeline).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này, DB tạo mới không cần chạy. Idempotent (MySQL không có
-- CREATE INDEX IF NOT EXISTS nên kiểm information_schema trước).
-- =============================================================================
USE airline_booking;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_outbox'
        AND INDEX_NAME = 'idx_booking_outbox_booking_created_at') = 0,
    'CREATE INDEX idx_booking_outbox_booking_created_at ON booking_outbox (booking_id, created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
