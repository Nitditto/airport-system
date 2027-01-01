-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table aircrafts (
    business_seats integer,
    cruising_speed_kmh integer,
    economy_seats integer,
    first_class_seats integer,
    is_available bit,
    max_altitude_ft integer,
    next_maintenance_date date,
    premium_economy_seats integer,
    range_km integer,
    registration_date date,
    seating_capacity integer not null,
    year_of_manufacture integer,
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16) not null,
    current_airport_id binary(16),
    id binary(16) not null,
    manufacturer varchar(50) not null,
    code varchar(255) not null,
    model varchar(255) not null,
    status enum ('ACTIVE','INACTIVE','MAINTENANCE','RETIRED') not null,
    primary key (id)
) engine=InnoDB;

create table airlines (
    created_at datetime(6) not null,
    updated_at datetime(6),
    headquarters_city_id binary(16),
    id binary(16) not null,
    owner_id binary(16) not null,
    updated_by_id binary(16),
    alias varchar(255),
    alliance varchar(255),
    email varchar(255),
    hours varchar(255),
    iata_code varchar(255) not null,
    icao_code varchar(255) not null,
    logo_url varchar(255),
    name varchar(255) not null,
    phone varchar(255),
    website varchar(255),
    status enum ('ACTIVE','BANNED','PENDING','SUSPENDED'),
    primary key (id)
) engine=InnoDB;

create index idx_aircraft_airline 
   on aircrafts (airline_id);

alter table aircrafts 
   add constraint UK3rkv3htx6c25ijn3bd00ro925 unique (code);

create index idx_airline_owner 
   on airlines (owner_id);

create index idx_airline_status 
   on airlines (status);

alter table airlines 
   add constraint UKjdcwwct3mtl4d1k83eyqync97 unique (iata_code);

alter table airlines 
   add constraint UKi1fik122ximup2cwhq8jae18u unique (icao_code);
