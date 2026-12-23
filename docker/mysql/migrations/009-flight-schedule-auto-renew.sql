-- =============================================================================
-- Tự gia hạn suất bay:
--   * flight_schedules: thêm auto_renew, generated_until và index cho job đêm.
--   * flight_instances: thêm UNIQUE (schedule_id, departure_date_time) để sinh lại không tạo suất trùng.
--
-- Chạy THỦ CÔNG trên database airline_flight đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự thêm cột/index mới; nhưng nếu bảng flight_instances ĐÃ có suất trùng thì việc tạo
-- unique index lỗi (chỉ log) và index không có. Vì vậy trên DB dev cũ hãy chạy bước 1 trước.
-- DB tạo mới (kể cả sau `docker compose down -v`) không cần chạy.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_flight;

-- 1) Tìm suất bay trùng (cùng lịch, cùng giờ khởi hành). PHẢI trống trước khi tạo unique index.
--    Nếu có dòng: giữ suất đã có booking/ghế đã bán, xoá các suất còn lại BẰNG TAY sau khi sao lưu bảng
--    (id là binary(16): đọc bằng BIN_TO_UUID(id)). Script này cố ý KHÔNG tự xoá.
SELECT BIN_TO_UUID(schedule_id) AS schedule_id, departure_date_time, COUNT(*) AS copies
FROM flight_instances
GROUP BY schedule_id, departure_date_time
HAVING COUNT(*) > 1;

-- 2) Cột mới trên flight_schedules (nullable: dòng cũ coi như auto_renew = false).
SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_flight' AND TABLE_NAME = 'flight_schedules' AND COLUMN_NAME = 'auto_renew') = 0,
              'ALTER TABLE flight_schedules ADD COLUMN auto_renew BIT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = 'airline_flight' AND TABLE_NAME = 'flight_schedules' AND COLUMN_NAME = 'generated_until') = 0,
              'ALTER TABLE flight_schedules ADD COLUMN generated_until DATE NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3) Index cho job đêm (lọc lịch bật tự gia hạn còn hiệu lực).
SET @sql = IF((SELECT COUNT(*) FROM information_schema.STATISTICS
               WHERE TABLE_SCHEMA = 'airline_flight' AND TABLE_NAME = 'flight_schedules'
                 AND INDEX_NAME = 'idx_flight_schedule_auto_renew') = 0,
              'CREATE INDEX idx_flight_schedule_auto_renew ON flight_schedules (auto_renew, is_active, end_date)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4) Chặn suất trùng. Chỉ chạy khi bước 1 không còn dòng nào.
SET @sql = IF((SELECT COUNT(*) FROM information_schema.STATISTICS
               WHERE TABLE_SCHEMA = 'airline_flight' AND TABLE_NAME = 'flight_instances'
                 AND INDEX_NAME = 'uk_flight_instance_schedule_departure') = 0,
              'CREATE UNIQUE INDEX uk_flight_instance_schedule_departure ON flight_instances (schedule_id, departure_date_time)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
