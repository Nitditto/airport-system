-- =============================================================================
-- Thêm trạng thái vé CHECKED_IN, BOARDED (check-in online / tại quầy). Hibernate tạo tickets.ticket_status là ENUM,
-- và ddl-auto: update KHÔNG thêm giá trị mới vào ENUM đã có, nên đổi cột sang VARCHAR(20).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại, KỂ CẢ DB dev (ddl-auto không sửa kiểu cột).
-- KHÔNG được mount vào initdb. Idempotent: chạy lại chỉ MODIFY cùng kiểu.
-- =============================================================================
USE airline_booking;

ALTER TABLE tickets MODIFY COLUMN ticket_status VARCHAR(20) NULL;
