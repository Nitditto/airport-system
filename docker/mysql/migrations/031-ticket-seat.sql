-- =============================================================================
-- Gắn ghế vào từng vé (PR feature/ticket-seat, feature/ticket-seat-backfill): thêm cột tickets.seat_instance_id
-- và điền ghế cho vé tạo trước khi có cột.
--
-- Vì sao điền được: bookings.seat_instance_ids ("uuid,uuid", UuidListConverter) lưu ghế theo đúng thứ tự hành khách
-- trong request đặt vé, đổi ghế giữ nguyên vị trí trong danh sách. Hành khách lưu bằng một saveAll theo cùng thứ tự,
-- id là UUIDv7 của Hibernate (tăng dần kể cả trong cùng mili giây), nên hành khách thứ k theo passenger_id ngồi ghế
-- thứ k. Chỉ điền khi số vé bằng số ghế của đơn; lệch thì để NULL (giao diện hiện ghế cả đơn).
--
-- Chạy THỦ CÔNG trên database airline_booking đã tồn tại (kể cả DB dev); KHÔNG được mount vào initdb.
-- DB tạo mới (kể cả sau docker compose down -v) không cần chạy: ddl-auto tạo cột, vé mới có ghế ngay lúc đặt.
-- Idempotent: thêm cột chỉ khi chưa có; bước điền chỉ đụng vé còn NULL.
-- =============================================================================
USE airline_booking;

-- 1. Thêm cột (ddl-auto: update cũng tự thêm, nhưng không điền dữ liệu cũ).
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tickets' AND COLUMN_NAME = 'seat_instance_id') = 0,
    'ALTER TABLE tickets ADD COLUMN seat_instance_id BINARY(16) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. Xem trước: mỗi vé còn NULL sẽ nhận ghế nào.
SELECT BIN_TO_UUID(m.booking_id) AS booking_id, BIN_TO_UUID(m.passenger_id) AS passenger_id,
       BIN_TO_UUID(m.ticket_id) AS ticket_id, m.seat_id AS new_seat_instance_id
FROM (
    SELECT x.ticket_id, x.booking_id, x.passenger_id, s.seat_id
    FROM (
        SELECT id AS ticket_id, booking_id, passenger_id, seat_instance_id,
               ROW_NUMBER() OVER (PARTITION BY booking_id ORDER BY passenger_id) AS pos,
               COUNT(*) OVER (PARTITION BY booking_id) AS ticket_count
        FROM tickets
    ) x
    JOIN bookings b ON b.id = x.booking_id
    JOIN JSON_TABLE(CONCAT('["', REPLACE(b.seat_instance_ids, ',', '","'), '"]'),
                    '$[*]' COLUMNS (pos FOR ORDINALITY, seat_id CHAR(36) PATH '$')) s ON s.pos = x.pos
    WHERE x.seat_instance_id IS NULL
      AND b.seat_instance_ids IS NOT NULL AND b.seat_instance_ids <> ''
      AND x.ticket_count = 1 + LENGTH(b.seat_instance_ids) - LENGTH(REPLACE(b.seat_instance_ids, ',', ''))
) m
ORDER BY m.booking_id, m.passenger_id;

-- 3. Điền ghế. Backup bảng tickets trước (vd. mysqldump airline_booking tickets > tickets-backup.sql),
--    xem kết quả bước 2, rồi bỏ comment và chạy khối dưới.
-- START TRANSACTION;
-- UPDATE tickets t
-- JOIN (
--     SELECT x.ticket_id, UNHEX(REPLACE(s.seat_id, '-', '')) AS seat_bin
--     FROM (
--         SELECT id AS ticket_id, booking_id,
--                ROW_NUMBER() OVER (PARTITION BY booking_id ORDER BY passenger_id) AS pos,
--                COUNT(*) OVER (PARTITION BY booking_id) AS ticket_count
--         FROM tickets
--     ) x
--     JOIN bookings b ON b.id = x.booking_id
--     JOIN JSON_TABLE(CONCAT('["', REPLACE(b.seat_instance_ids, ',', '","'), '"]'),
--                     '$[*]' COLUMNS (pos FOR ORDINALITY, seat_id CHAR(36) PATH '$')) s ON s.pos = x.pos
--     WHERE b.seat_instance_ids IS NOT NULL AND b.seat_instance_ids <> ''
--       AND x.ticket_count = 1 + LENGTH(b.seat_instance_ids) - LENGTH(REPLACE(b.seat_instance_ids, ',', ''))
-- ) m ON m.ticket_id = t.id
-- SET t.seat_instance_id = m.seat_bin
-- WHERE t.seat_instance_id IS NULL;
-- COMMIT;
