-- =============================================================================
-- Index airlines.status cho bộ lọc trạng thái của danh sách admin (GET /api/airlines?status=).
--
-- Chạy THỦ CÔNG trên database airline đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo index này. Chạy một lần (MySQL không hỗ trợ CREATE INDEX IF NOT EXISTS).
-- =============================================================================
USE airline;

CREATE INDEX idx_airline_status ON airlines (status);
