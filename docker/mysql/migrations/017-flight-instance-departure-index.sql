-- =============================================================================
-- Index cho admin xem chuyến của mọi hãng theo ngày khởi hành (GET /api/admin/flight-instances).
--
-- Chạy THỦ CÔNG trên database airline_flight đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Idempotent (MySQL không có CREATE INDEX IF NOT EXISTS nên kiểm
-- information_schema trước).
-- =============================================================================
USE airline_flight;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_instances'
        AND INDEX_NAME = 'idx_flight_instance_departure') = 0,
    'CREATE INDEX idx_flight_instance_departure ON flight_instances (departure_date_time)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
