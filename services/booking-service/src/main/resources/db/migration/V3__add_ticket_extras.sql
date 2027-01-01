-- Suất ăn và dịch vụ mua thêm theo từng hành khách. Vé cũ để NULL, đọc danh sách trên bookings như trước.
alter table tickets
    add column meal_ids varchar(400),
    add column ancillary_ids varchar(400);
