-- =============================================================================
-- Tạo bảng saved_passengers (hành khách khách hàng lưu sẵn để điền nhanh khi đặt vé, tối đa 20 người mỗi tài khoản).
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto. Idempotent.
-- =============================================================================
USE airline_user;

CREATE TABLE IF NOT EXISTS saved_passengers (
    id             BINARY(16)    NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    updated_at     DATETIME(6)   NULL,
    user_id        BINARY(16)    NOT NULL,
    first_name     VARCHAR(100)  NOT NULL,
    last_name      VARCHAR(100)  NOT NULL,
    date_of_birth  DATE          NOT NULL,
    gender         VARCHAR(16)   NOT NULL,
    nationality    VARCHAR(60)   NULL,
    email          VARCHAR(255)  NULL,
    phone          VARCHAR(10)   NULL,
    PRIMARY KEY (id),
    KEY idx_saved_passenger_user_created (user_id, created_at)
);
