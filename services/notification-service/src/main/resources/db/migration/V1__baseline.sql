-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table notifications (
    attempts integer not null,
    created_at datetime(6) not null,
    sent_at datetime(6),
    updated_at datetime(6),
    booking_id binary(16),
    event_id binary(16) not null,
    id binary(16) not null,
    last_error varchar(500),
    recipient varchar(255) not null,
    subject varchar(255) not null,
    status enum ('FAILED','PENDING','SENT') not null,
    type varchar(32) not null,
    primary key (id)
) engine=InnoDB;

create index idx_notifications_booking_id 
   on notifications (booking_id);

create index idx_notifications_status_created_at 
   on notifications (status, created_at);

alter table notifications 
   add constraint UKac78n2m06mq3l84owt8kudisn unique (event_id);
