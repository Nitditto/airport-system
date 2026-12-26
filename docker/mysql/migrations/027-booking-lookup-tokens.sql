-- =============================================================================
-- Tạo bảng booking_lookup_tokens (link xem booking không cần đăng nhập, dùng một lần trong 30 phút, chỉ lưu SHA-256;
-- số dòng của booking trong một giờ là giới hạn số lần xin link).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto. Idempotent.
-- =============================================================================
USE airline_booking;

CREATE TABLE IF NOT EXISTS booking_lookup_tokens (
    id          BINARY(16)   NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    updated_at  DATETIME(6)  NULL,
    booking_id  BINARY(16)   NOT NULL,
    token_hash  VARCHAR(64)  NOT NULL,
    expires_at  DATETIME(6)  NOT NULL,
    used_at     DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY idx_booking_lookup_token_hash (token_hash),
    KEY idx_booking_lookup_booking_created (booking_id, created_at)
);
