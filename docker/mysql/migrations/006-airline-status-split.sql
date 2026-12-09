-- =============================================================================
-- Tách airlines.status: INACTIVE -> PENDING (chờ duyệt) / SUSPENDED (admin tạm dừng).
--
-- Chạy THỦ CÔNG trên database airline đã tồn tại; KHÔNG được mount vào initdb.
-- Hibernate 6+ tạo cột này kiểu ENUM nên ddl-auto: update KHÔNG thêm được giá trị mới -> đổi sang VARCHAR.
-- Dữ liệu cũ không phân biệt được "chờ duyệt" với "tạm dừng": mọi INACTIVE thành PENDING (giữ nguyên quyền ghi
-- như trước). Hãng nào thực ra đang bị tạm dừng thì admin gọi lại POST /api/airlines/{id}/suspend.
-- Idempotent.
-- =============================================================================
USE airline;

ALTER TABLE airlines MODIFY COLUMN status VARCHAR(16) NULL;
UPDATE airlines SET status = 'PENDING' WHERE status = 'INACTIVE';
