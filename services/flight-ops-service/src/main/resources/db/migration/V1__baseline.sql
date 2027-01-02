-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table flight_instances (
    available_seats integer not null,
    is_active bit,
    max_advance_booking_days integer,
    min_advance_booking_days integer,
    total_seats integer not null,
    arrival_date_time datetime(6),
    created_at datetime(6) not null,
    departure_date_time datetime(6),
    updated_at datetime(6),
    airline_id binary(16),
    arrival_airport_id binary(16) not null,
    departure_airport_id binary(16) not null,
    flight_id binary(16) not null,
    id binary(16) not null,
    schedule_id binary(16) not null,
    status enum ('ARRIVED','BOARDING','CANCELLED','COMPLETED','DELAYED','DEPARTED','DIVERTED','IN_AIR','LANDED','SCHEDULED') not null,
    primary key (id)
) engine=InnoDB;

create table flight_schedules (
    arrival_time time(0) not null,
    auto_renew bit,
    departure_time time(0) not null,
    end_date date not null,
    generated_until date,
    is_active bit,
    start_date date not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    arrival_airport_id binary(16) not null,
    departure_airport_id binary(16) not null,
    flight_id binary(16) not null,
    id binary(16) not null,
    operating_days varchar(80),
    primary key (id)
) engine=InnoDB;

create table flights (
    status tinyint,
    created_at datetime(6) not null,
    updated_at datetime(6),
    aircraft_id binary(16) not null,
    airline_id binary(16) not null,
    arrival_airport_id binary(16) not null,
    departure_airport_id binary(16) not null,
    id binary(16) not null,
    flight_number varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create index idx_flight_instance_airline_departure 
   on flight_instances (airline_id, departure_date_time);

create index idx_flight_instance_flight 
   on flight_instances (flight_id);

create index idx_flight_instance_route_departure 
   on flight_instances (departure_airport_id, arrival_airport_id, departure_date_time);

create index idx_flight_instance_departure 
   on flight_instances (departure_date_time);

alter table flight_instances 
   add constraint uk_flight_instance_schedule_departure unique (schedule_id, departure_date_time);

create index idx_flight_schedule_flight 
   on flight_schedules (flight_id);

create index idx_flight_schedule_auto_renew 
   on flight_schedules (auto_renew, is_active, end_date);

create index idx_flight_airline_airports 
   on flights (airline_id, departure_airport_id, arrival_airport_id);

alter table flights 
   add constraint UK6bx3i9v6ikjiy0ru5ybor8t7 unique (flight_number);
