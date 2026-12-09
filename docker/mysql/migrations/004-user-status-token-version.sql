-- =============================================================================
-- Thêm users.status (ACTIVE/LOCKED) và users.token_version cho khoá tài khoản / thu hồi token.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm hai cột này; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao (MySQL 8.0.29+ hỗ trợ IF NOT EXISTS ở ADD COLUMN).
-- =============================================================================
USE airline_user;

ALTER TABLE users ADD COLUMN IF NOT EXISTS status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE users ADD COLUMN IF NOT EXISTS token_version INT NOT NULL DEFAULT 0;
