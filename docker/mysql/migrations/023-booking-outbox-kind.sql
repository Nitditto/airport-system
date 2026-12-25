-- =============================================================================
-- Cột kind trên booking_outbox (feature/flight-reschedule-email): dòng FLIGHT_RESCHEDULED là email báo giờ khởi hành
-- mới, không phải một lần đổi trạng thái booking. NULL = đổi trạng thái như trước, dòng cũ giữ nguyên.
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột này, DB tạo mới không cần chạy. Idempotent (kiểm information_schema).
-- =============================================================================
USE airline_booking;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_outbox' AND COLUMN_NAME = 'kind') = 0,
    'ALTER TABLE booking_outbox ADD COLUMN kind VARCHAR(30) NULL',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
