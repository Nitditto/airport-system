-- =============================================================================
-- Index (role, status) trên users: kiểm "người gọi còn là admin hoạt động" khoá dòng theo role + status
-- (feature/last-admin-guard), và lọc danh sách user theo role/trạng thái.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này, DB tạo mới không cần chạy. Idempotent (MySQL không có
-- CREATE INDEX IF NOT EXISTS nên kiểm information_schema trước).
-- =============================================================================
USE airline_user;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
        AND INDEX_NAME = 'idx_users_role_status') = 0,
    'CREATE INDEX idx_users_role_status ON users (role, status)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
