-- Script tay 028 đổi cột sang varchar; database chưa chạy thì enum thiếu CHECKED_IN, BOARDED. Đưa cả hai về một dạng.
alter table tickets modify column ticket_status
    enum ('BOARDED','BOOKED','CANCELLED','CHECKED_IN','EXPIRED','REFUNDED','USED') null;
