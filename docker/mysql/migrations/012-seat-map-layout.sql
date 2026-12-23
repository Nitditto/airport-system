-- =============================================================================
-- Bố cục sơ đồ ghế theo mẫu: seat_maps thêm cột layout, start_row, total_seats.
-- Dòng cũ để NULL: layout NULL = bố cục trái/phải cũ, start_row NULL = 1, total_seats NULL = số hàng x (trái + phải).
--
-- Chạy THỦ CÔNG trên database airline_seat đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột; DB tạo mới không cần chạy. Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_seat;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'layout') = 0,
              'ALTER TABLE seat_maps ADD COLUMN layout VARCHAR(32) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'start_row') = 0,
              'ALTER TABLE seat_maps ADD COLUMN start_row INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'total_seats') = 0,
              'ALTER TABLE seat_maps ADD COLUMN total_seats INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
