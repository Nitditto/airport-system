-- =============================================================================
-- Thêm users.status (ACTIVE/LOCKED) và users.token_version cho khoá tài khoản / thu hồi token.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm hai cột này; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_user;

-- MySQL không có ADD COLUMN IF NOT EXISTS (chỉ MariaDB): kiểm information_schema rồi mới ALTER.
SET @sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'status') = 0,
    'ALTER TABLE users ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''ACTIVE''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'token_version') = 0,
    'ALTER TABLE users ADD COLUMN token_version INT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
