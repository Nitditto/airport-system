-- Bảng mới nên không nằm trong V1: DB cũ được baseline ở V1 sẽ bỏ qua V1. IF NOT EXISTS cho DB đã được Hibernate tạo.
create table if not exists flight_event_outbox (
    attempts integer not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    id binary(16) not null,
    last_error varchar(500),
    event_key varchar(255) not null,
    event_type varchar(255) not null,
    payload text not null,
    topic varchar(255) not null,
    primary key (id),
    index idx_flight_event_outbox_created (created_at)
) engine=InnoDB;
