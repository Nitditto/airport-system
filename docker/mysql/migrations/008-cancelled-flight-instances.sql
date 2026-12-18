-- =============================================================================
-- Tạo bảng cancelled_flight_instances (chuyến bị hãng huỷ mà booking-service còn phải huỷ booking + hoàn tiền).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng này; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_booking;

CREATE TABLE IF NOT EXISTS cancelled_flight_instances (
    id                 BINARY(16)  NOT NULL,
    created_at         DATETIME(6) NOT NULL,
    updated_at         DATETIME(6) NULL,
    flight_instance_id BINARY(16)  NOT NULL,
    completed_at       DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY idx_cancelled_flight_instance_id (flight_instance_id),
    KEY idx_cancelled_flight_completed_at (completed_at)
);
