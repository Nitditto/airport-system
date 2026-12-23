-- =============================================================================
-- Thêm users.must_change_password: tài khoản admin tạo hoặc cấp lại mật khẩu phải tự đổi mật khẩu lần đầu.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_user;

SET @sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'must_change_password') = 0,
    'ALTER TABLE users ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
