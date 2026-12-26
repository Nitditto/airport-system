-- =============================================================================
-- Nhân viên hãng (ROLE_AIRLINE_STAFF): thêm cột users.airline_id + index, và bỏ CHECK của cột users.role.
-- Hibernate sinh CHECK (role between 0 and 2) cho enum lưu ORDINAL; ddl-auto: update không sửa CHECK nên
-- giá trị mới (3) bị MySQL từ chối khi chưa bỏ.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại (kể cả DB dev); KHÔNG được mount vào initdb. Idempotent.
-- =============================================================================
USE airline_user;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'airline_id') = 0,
    'ALTER TABLE users ADD COLUMN airline_id BINARY(16) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
        AND INDEX_NAME = 'idx_users_airline_role') = 0,
    'CREATE INDEX idx_users_airline_role ON users (airline_id, role)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @check = (SELECT tc.CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS tc
    JOIN information_schema.CHECK_CONSTRAINTS cc
      ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME
    WHERE tc.TABLE_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'users' AND tc.CONSTRAINT_TYPE = 'CHECK'
      AND cc.CHECK_CLAUSE LIKE '%`role`%' LIMIT 1);
SET @sql = IF(@check IS NULL, 'SELECT 1', CONCAT('ALTER TABLE users DROP CHECK `', @check, '`'));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
