-- Database cũ chưa chạy script tay 025 còn enum thiếu loại thông báo mới.
alter table notifications modify column type varchar(32) not null;
