-- Database cũ chưa chạy script tay 003 thì enum thiếu DUPLICATE; validate của Hibernate không phát hiện được.
alter table payments modify column status
    enum ('CANCELLED','DUPLICATE','FAILED','PENDING','PROCESSING','REFUNDED','SUCCESS') null;
