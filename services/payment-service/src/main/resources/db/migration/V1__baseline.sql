-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table payments (
    amount float(53),
    charge_currency varchar(3),
    fx_margin_percent float(53),
    fx_rate float(53),
    charge_amount_minor bigint,
    created_at datetime(6) not null,
    last_reconciled_at datetime(6),
    link_expires_at datetime(6),
    paid_at datetime(6),
    updated_at datetime(6),
    provider_create_date varchar(14),
    booking_id binary(16) not null,
    id binary(16) not null,
    paid_booking_id binary(16),
    user_id binary(16) not null,
    fx_source varchar(200),
    checkout_url varchar(2048),
    failure_reason varchar(255),
    provider_payment_id varchar(255),
    refund_id varchar(255),
    transaction_id varchar(255),
    provider enum ('RAZORPAY','STRIPE','VNPAY'),
    status enum ('CANCELLED','DUPLICATE','FAILED','PENDING','PROCESSING','REFUNDED','SUCCESS'),
    primary key (id)
) engine=InnoDB;

create table refunds (
    amount float(53) not null,
    attempts integer not null,
    outcome_unknown bit not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    version bigint,
    booking_id binary(16) not null,
    id binary(16) not null,
    payment_id binary(16) not null,
    user_id binary(16) not null,
    provider_transaction_no varchar(64),
    request_id varchar(64),
    failure_reason varchar(500),
    reason varchar(255),
    status enum ('FAILED','PENDING','SUCCESS') not null,
    primary key (id)
) engine=InnoDB;

create index idx_payment_booking_status 
   on payments (booking_id, status);

create index idx_payment_user 
   on payments (user_id);

create index idx_payment_status_created 
   on payments (status, created_at);

create index idx_payment_provider_created 
   on payments (provider, created_at);

alter table payments 
   add constraint uk_payment_paid_booking unique (paid_booking_id);

create index idx_refund_status 
   on refunds (status);

alter table refunds 
   add constraint uk_refund_payment unique (payment_id);
