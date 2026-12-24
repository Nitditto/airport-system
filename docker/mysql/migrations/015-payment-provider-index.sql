-- =============================================================================
-- Index cho admin lọc payment theo cổng thanh toán (GET /api/admin/payments?provider=).
--
-- Chạy THỦ CÔNG trên database airline_payment đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Idempotent (MySQL không có CREATE INDEX IF NOT EXISTS nên kiểm
-- information_schema trước).
-- =============================================================================
USE airline_payment;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND INDEX_NAME = 'idx_payment_provider_created') = 0,
    'CREATE INDEX idx_payment_provider_created ON payments (provider, created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
