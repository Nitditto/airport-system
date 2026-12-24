-- =============================================================================
-- Sân bay không xoá cứng nữa: DELETE /api/airports/{id} đặt active = false (chuyến cũ vẫn trỏ tới id).
-- Danh sách công khai chỉ trả sân bay active; admin xem tất cả ở GET /api/admin/airports.
--
-- Chạy THỦ CÔNG trên database airline_location đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột (entity khai DEFAULT 1 nên dòng cũ vẫn active).
-- Idempotent: kiểm information_schema trước.
-- =============================================================================
USE airline_location;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'airports' AND COLUMN_NAME = 'active') = 0,
    'ALTER TABLE airports ADD COLUMN active BIT(1) NOT NULL DEFAULT 1', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
