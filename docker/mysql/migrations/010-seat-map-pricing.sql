-- =============================================================================
-- Phụ thu chọn ghế: seat_maps thêm cột window_surcharge, aisle_surcharge, front_rows, front_row_surcharge.
-- Dòng cũ để NULL = không khai quy tắc, dùng phụ thu mặc định theo loại ghế (seat.pricing.*).
--
-- Chạy THỦ CÔNG trên database airline_seat đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột; DB tạo mới không cần chạy. Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_seat;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'window_surcharge') = 0,
              'ALTER TABLE seat_maps ADD COLUMN window_surcharge DOUBLE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'aisle_surcharge') = 0,
              'ALTER TABLE seat_maps ADD COLUMN aisle_surcharge DOUBLE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'front_rows') = 0,
              'ALTER TABLE seat_maps ADD COLUMN front_rows INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_seat' AND TABLE_NAME = 'seat_maps' AND COLUMN_NAME = 'front_row_surcharge') = 0,
              'ALTER TABLE seat_maps ADD COLUMN front_row_surcharge DOUBLE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

