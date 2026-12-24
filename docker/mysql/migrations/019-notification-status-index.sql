-- =============================================================================
-- Index cho admin xem nhật ký email theo trạng thái, mới nhất trước (GET /api/admin/notifications).
--
-- Chạy THỦ CÔNG trên database airline_notification đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Idempotent (MySQL không có CREATE INDEX IF NOT EXISTS nên kiểm
-- information_schema trước).
-- =============================================================================
USE airline_notification;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications'
        AND INDEX_NAME = 'idx_notifications_status_created_at') = 0,
    'CREATE INDEX idx_notifications_status_created_at ON notifications (status, created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
