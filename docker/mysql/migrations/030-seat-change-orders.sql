-- =============================================================================
-- Tạo bảng seat_change_orders: đổi sang ghế đắt hơn, khách trả phần chênh qua cổng thanh toán.
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto. Idempotent.
-- =============================================================================
USE airline_booking;

CREATE TABLE IF NOT EXISTS seat_change_orders (
    id                     BINARY(16)   NOT NULL,
    created_at             DATETIME(6)  NOT NULL,
    updated_at             DATETIME(6)  NULL,
    booking_id             BINARY(16)   NOT NULL,
    user_id                BINARY(16)   NOT NULL,
    from_seat_instance_id  BINARY(16)   NOT NULL,
    to_seat_instance_id    BINARY(16)   NOT NULL,
    amount                 DOUBLE       NOT NULL,
    status                 VARCHAR(20)  NOT NULL,
    expires_at             DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY idx_seat_change_booking_status (booking_id, status)
);
