alter table wallet_entries modify column type enum ('PAYMENT','REFUND','TOP_UP','TRANSFER_IN','TRANSFER_OUT') not null;

alter table wallet_entries add column counterparty_code varchar(11) null;
