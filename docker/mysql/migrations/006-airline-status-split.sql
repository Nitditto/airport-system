-- =============================================================================
-- Tách airlines.status: INACTIVE -> PENDING (chờ duyệt) / SUSPENDED (admin tạm dừng).
--
-- Chạy THỦ CÔNG trên database airline đã tồn tại; KHÔNG được mount vào initdb.
-- Hibernate 6+ tạo cột này kiểu ENUM nên ddl-auto: update KHÔNG thêm được giá trị mới -> đổi sang VARCHAR.
-- Dữ liệu cũ không phân biệt được "chờ duyệt" với "tạm dừng": mọi INACTIVE thành PENDING (giữ nguyên quyền ghi
-- như trước). Hãng nào thực ra đang bị tạm dừng thì admin gọi lại POST /api/airlines/{id}/suspend.
-- Idempotent.
--
-- BACKUP bảng trước khi chạy:  CREATE TABLE airlines_bak_006 AS SELECT * FROM airlines;
-- UPDATE KHÔNG được comment như các script sửa dữ liệu khác: giá trị INACTIVE không còn trong enum AirlineStatus,
-- để nguyên thì mọi lần đọc hãng đó đều lỗi khi Hibernate map. Bước (1) cho xem trước các dòng sẽ bị đổi.
-- =============================================================================
USE airline;

ALTER TABLE airlines MODIFY COLUMN status VARCHAR(16) NULL;

-- (1) Xem trước đúng các dòng sẽ bị đổi.
SELECT BIN_TO_UUID(id) AS id, name, status FROM airlines WHERE status = 'INACTIVE';

-- (2) Chỉ sửa dòng khớp điều kiện.
START TRANSACTION;
UPDATE airlines SET status = 'PENDING' WHERE status = 'INACTIVE';
COMMIT;
