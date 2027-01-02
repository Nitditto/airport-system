alter table wallet_entries modify column type enum ('ADJUSTMENT','PAYMENT','REFUND','TOP_UP','TRANSFER_IN','TRANSFER_OUT') not null;

alter table wallet_entries add column note varchar(100) null;
