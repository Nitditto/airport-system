-- =============================================================================
-- Tạo bảng audit_events: nhật ký thao tác ghi của admin, user-service lưu từ topic audit.event.recorded.
--
-- Chạy THỦ CÔNG trên database airline_user đã tồn tại; KHÔNG được mount vào initdb.
-- ddl-auto: update của dev tự tạo bảng; script dành cho môi trường không bật ddl-auto.
-- Idempotent: chạy lại nhiều lần không sao.
-- =============================================================================
USE airline_user;

CREATE TABLE IF NOT EXISTS audit_events (
    id            BINARY(16)   NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NULL,
    event_id      BINARY(16)   NOT NULL,
    occurred_at   DATETIME(6)  NOT NULL,
    actor_id      BINARY(16)   NOT NULL,
    actor_role    VARCHAR(32)  NOT NULL,
    action        VARCHAR(64)  NOT NULL,
    resource_type VARCHAR(48)  NOT NULL,
    resource_id   BINARY(16)   NULL,
    airline_id    BINARY(16)   NULL,
    detail        TEXT         NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_audit_events_event_id (event_id),
    KEY idx_audit_events_actor (actor_id),
    KEY idx_audit_events_resource (resource_type, resource_id),
    KEY idx_audit_events_action (action),
    KEY idx_audit_events_occurred_at (occurred_at)
);
