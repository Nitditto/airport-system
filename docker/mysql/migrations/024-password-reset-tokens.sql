-- =============================================================================
-- Tạo bảng password_reset_tokens (link quên mật khẩu dùng một lần, chỉ lưu SHA-256; số dòng của user trong một giờ
-- là giới hạn số lần xin link).
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto. Idempotent.
-- =============================================================================
USE airline_user;

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id          BINARY(16)   NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    updated_at  DATETIME(6)  NULL,
    user_id     BINARY(16)   NOT NULL,
    token_hash  VARCHAR(64)  NOT NULL,
    expires_at  DATETIME(6)  NOT NULL,
    used_at     DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY idx_password_reset_token_hash (token_hash),
    KEY idx_password_reset_user_created (user_id, created_at)
);
