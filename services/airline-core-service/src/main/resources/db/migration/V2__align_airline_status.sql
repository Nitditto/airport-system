-- Database cũ còn enum ('ACTIVE','BANNED','INACTIVE') hoặc varchar (script tay 006): đưa về đúng enum của entity.
alter table airlines modify column status varchar(16) null;

update airlines set status = 'PENDING' where status = 'INACTIVE';

alter table airlines modify column status enum ('ACTIVE','BANNED','PENDING','SUSPENDED') null;
