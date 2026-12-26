-- =============================================================================
-- Gắn ghế vào từng vé: thêm cột tickets.seat_instance_id.
-- Vé cũ: đơn một hành khách lấy luôn ghế duy nhất của đơn; đơn nhiều khách để NULL (không biết ghế nào của ai,
-- giao diện hiện ghế cả đơn như trước).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột nhưng không điền dữ liệu cũ. Idempotent.
-- =============================================================================
USE airline_booking;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tickets' AND COLUMN_NAME = 'seat_instance_id') = 0,
    'ALTER TABLE tickets ADD COLUMN seat_instance_id BINARY(16) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- seat_instance_ids lưu dạng "uuid,uuid" (UuidListConverter); không có dấu phẩy = đúng một ghế.
UPDATE tickets t
JOIN bookings b ON b.id = t.booking_id
JOIN (SELECT booking_id FROM tickets GROUP BY booking_id HAVING COUNT(*) = 1) one ON one.booking_id = t.booking_id
SET t.seat_instance_id = UNHEX(REPLACE(b.seat_instance_ids, '-', ''))
WHERE t.seat_instance_id IS NULL
  AND b.seat_instance_ids IS NOT NULL AND b.seat_instance_ids <> ''
  AND LOCATE(',', b.seat_instance_ids) = 0;
