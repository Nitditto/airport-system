-- =============================================================================
-- Tạo bảng refresh_tokens (refresh token dùng một lần, chỉ lưu SHA-256).
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_user;

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id            BINARY(16)   NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NULL,
    user_id       BINARY(16)   NOT NULL,
    token_hash    VARCHAR(64)  NOT NULL,
    token_version INT          NOT NULL,
    expires_at    DATETIME(6)  NOT NULL,
    revoked_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY idx_refresh_token_hash (token_hash),
    KEY idx_refresh_token_user_id (user_id)
);
