-- =============================================================================
-- Index airlines.status cho bộ lọc trạng thái của danh sách admin (GET /api/airlines?status=).
--
-- Chạy THỦ CÔNG trên database airline đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Idempotent (MySQL không có CREATE INDEX IF NOT EXISTS nên kiểm
-- information_schema trước).
-- =============================================================================
USE airline;

SET @sql := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'airlines' AND INDEX_NAME = 'idx_airline_status') = 0,
    'CREATE INDEX idx_airline_status ON airlines (status)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
