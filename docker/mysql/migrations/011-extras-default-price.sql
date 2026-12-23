-- =============================================================================
-- Giá mặc định của suất ăn và dịch vụ đi kèm:
--   * meals: thêm default_price.
--   * ancillary: thêm default_price và included_from_cabin (hạng ghế thấp nhất được tặng kèm).
-- Dòng cũ để NULL = chưa khai giá mặc định, nút "áp giá mặc định" bỏ qua mục đó.
--
-- Chạy THỦ CÔNG trên database airline_ancillary đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột; DB tạo mới không cần chạy. Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_ancillary;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_ancillary' AND TABLE_NAME = 'meals' AND COLUMN_NAME = 'default_price') = 0,
              'ALTER TABLE meals ADD COLUMN default_price DOUBLE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_ancillary' AND TABLE_NAME = 'ancillary' AND COLUMN_NAME = 'default_price') = 0,
              'ALTER TABLE ancillary ADD COLUMN default_price DOUBLE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_ancillary' AND TABLE_NAME = 'ancillary' AND COLUMN_NAME = 'included_from_cabin') = 0,
              'ALTER TABLE ancillary ADD COLUMN included_from_cabin VARCHAR(255) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
