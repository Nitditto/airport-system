-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table airports (
    active bit(1) not null default 1 not null,
    iata_code varchar(3) not null,
    latitude float(53),
    longitude float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    city_id binary(16) not null,
    id binary(16) not null,
    time_zone_id varchar(50),
    name varchar(255) not null,
    postal_code varchar(255),
    street varchar(255),
    primary key (id)
) engine=InnoDB;

create table cities (
    created_at datetime(6) not null,
    updated_at datetime(6),
    region_code varchar(10),
    id binary(16) not null,
    time_zone_id varchar(50),
    city_code varchar(255) not null,
    country_code varchar(255) not null,
    country_name varchar(255) not null,
    name varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create index idx_airport_city 
   on airports (city_id);

alter table airports 
   add constraint UKrck10qn096aw10ds8rjqf35ah unique (iata_code);

alter table cities 
   add constraint UKmmxm1v9ejho8cyhd1xs01g0w8 unique (city_code);
