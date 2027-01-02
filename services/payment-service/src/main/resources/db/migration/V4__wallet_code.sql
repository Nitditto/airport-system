alter table wallets add column code varchar(11) null;

update wallets set code = concat('SL-', hex(random_bytes(4)));

alter table wallets modify column code varchar(11) not null;

alter table wallets add constraint uk_wallet_code unique (code);
