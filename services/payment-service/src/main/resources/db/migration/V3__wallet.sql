alter table payments modify column provider enum ('RAZORPAY','STRIPE','VNPAY','WALLET') null;

create table wallets (
    balance float(53) not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    id binary(16) not null,
    user_id binary(16) not null,
    primary key (id)
) engine=InnoDB;

alter table wallets add constraint uk_wallet_user unique (user_id);

create table wallet_entries (
    amount float(53) not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    booking_id binary(16),
    id binary(16) not null,
    reference_id binary(16) not null,
    user_id binary(16) not null,
    type enum ('PAYMENT','REFUND','TOP_UP') not null,
    primary key (id)
) engine=InnoDB;

alter table wallet_entries add constraint uk_wallet_entry_reference unique (type, reference_id);

create index idx_wallet_entry_user_created on wallet_entries (user_id, created_at);
