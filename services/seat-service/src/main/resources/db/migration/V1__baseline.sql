-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table cabin_classes (
    display_order integer not null,
    is_active bit not null,
    is_bookable bit not null,
    typical_seat_pitch integer,
    typical_seat_width integer,
    created_at datetime(6) not null,
    updated_at datetime(6),
    aircraft_id binary(16) not null,
    id binary(16) not null,
    code varchar(255) not null,
    description varchar(255),
    seat_type varchar(255),
    name enum ('BUSINESS','ECONOMY','FIRST','PREMIUM_ECONOMY') not null,
    primary key (id)
) engine=InnoDB;

create table flight_instance_cabins (
    airline_fees float(53),
    aisle_surcharge float(53),
    base_fare float(53) not null,
    booked_seats integer not null,
    current_price float(53),
    is_active bit not null,
    taxes_and_fees float(53),
    total_seats integer not null,
    window_surcharge float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    cabin_class_id binary(16) not null,
    flight_instance_id binary(16) not null,
    id binary(16) not null,
    primary key (id)
) engine=InnoDB;

create table seat_instances (
    fare float(53),
    is_available bit not null,
    is_booked bit not null,
    premium_super_charge float(53),
    created_at datetime(6) not null,
    held_until datetime(6),
    updated_at datetime(6),
    version bigint,
    flight_id binary(16) not null,
    flight_instance_cabin_id binary(16) not null,
    flight_instance_id binary(16) not null,
    flight_schedule_id binary(16),
    held_by binary(16),
    id binary(16) not null,
    seat_id binary(16) not null,
    seat_map_id binary(16) not null,
    status enum ('AVAILABLE','BLOCKED','BOOKED','HELD','OCCUPIED') not null,
    primary key (id)
) engine=InnoDB;

create table seat_maps (
    aisle_surcharge float(53),
    front_row_surcharge float(53),
    front_rows integer,
    left_seats_per_row integer not null,
    right_seats_per_row integer not null,
    start_row integer,
    total_rows integer not null,
    total_seats integer,
    window_surcharge float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16) not null,
    cabin_class_id binary(16) not null,
    id binary(16) not null,
    layout varchar(32),
    name varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create table seats (
    base_price float(53),
    column_letter varchar(1),
    has_extra_legroom bit not null,
    has_extra_width bit not null,
    has_power_outlet bit not null,
    has_tv_screen bit not null,
    is_active bit not null,
    is_available bit not null,
    is_booked bit not null,
    is_emergency_exit bit not null,
    premium_super_charge float(53),
    recline_angle integer,
    seat_pitch integer,
    seat_row integer not null,
    seat_width integer,
    created_at datetime(6) not null,
    updated_at datetime(6),
    version bigint,
    cabin_class_id binary(16) not null,
    id binary(16) not null,
    seat_map_id binary(16) not null,
    seat_number varchar(255) not null,
    seat_type enum ('AISLE','EXTRA_LEGROOM','MIDDLE','WINDOW'),
    primary key (id)
) engine=InnoDB;

alter table cabin_classes 
   add constraint uk_cabin_aircraft_name unique (aircraft_id, name);

alter table cabin_classes 
   add constraint uk_cabin_aircraft_code unique (aircraft_id, code);

create index idx_fic_flight_instance 
   on flight_instance_cabins (flight_instance_id);

create index idx_fic_cabin_class 
   on flight_instance_cabins (cabin_class_id);

alter table flight_instance_cabins 
   add constraint uk_fic_flight_instance_cabin_class unique (flight_instance_id, cabin_class_id);

create index idx_seat_instance_cabin 
   on seat_instances (flight_instance_cabin_id);

create index idx_seat_instance_seat 
   on seat_instances (seat_id);

create index idx_seat_instance_flight_instance 
   on seat_instances (flight_instance_id);

alter table seat_instances 
   add constraint uk_seat_instance_cabin_seat unique (flight_instance_cabin_id, seat_id);

create index idx_seat_map_cabin 
   on seat_maps (cabin_class_id);

create index idx_seat_map_airline 
   on seat_maps (airline_id);

alter table seat_maps 
   add constraint UK701xipgrjfahnib4k54r982kt unique (cabin_class_id);

create index idx_seat_seat_map 
   on seats (seat_map_id);

create index idx_seat_cabin_class 
   on seats (cabin_class_id);

alter table seats 
   add constraint uk_seat_map_seat_number unique (seat_map_id, seat_number);
