-- =============================================================================
-- Đổi notifications.type từ ENUM (Hibernate tự tạo) sang VARCHAR(32): ddl-auto: update KHÔNG thêm giá trị vào ENUM đã
-- có, nên BOOKING_RESCHEDULED và PASSWORD_RESET không ghi được ("Data truncated") trên DB tạo trước đó.
--
-- Chạy THỦ CÔNG trên database airline_notification đã tồn tại, KỂ CẢ DB dev (ddl-auto không sửa kiểu cột).
-- KHÔNG được mount vào initdb. Idempotent: chạy lại chỉ MODIFY cùng kiểu.
-- =============================================================================
USE airline_notification;

ALTER TABLE notifications MODIFY COLUMN type VARCHAR(32) NOT NULL;
