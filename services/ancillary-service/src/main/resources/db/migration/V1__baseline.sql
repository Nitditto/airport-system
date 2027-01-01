-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table ancillary (
    default_price float(53),
    display_order integer,
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16),
    id binary(16) not null,
    description varchar(255),
    metadata varchar(255),
    name varchar(255) not null,
    rfisc varchar(255),
    sub_type varchar(255),
    included_from_cabin enum ('BUSINESS','ECONOMY','FIRST','PREMIUM_ECONOMY'),
    type enum ('BAGGAGE','TRAVEL_PROTECTION'),
    primary key (id)
) engine=InnoDB;

create table flight_cabin_ancillary (
    available bit,
    included_in_fare bit,
    max_quantity integer,
    price float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    ancillary_id binary(16) not null,
    cabin_class_id binary(16) not null,
    flight_id binary(16) not null,
    id binary(16) not null,
    primary key (id)
) engine=InnoDB;

create table flight_meal (
    available bit,
    display_order integer,
    price float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    flight_id binary(16) not null,
    id binary(16) not null,
    meal_id binary(16) not null,
    primary key (id)
) engine=InnoDB;

create table insurance_coverages (
    active bit not null,
    coverage_amount float(53) not null,
    display_order integer,
    is_flat bit not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    ancillary_id binary(16) not null,
    id binary(16) not null,
    emergency_contact varchar(100),
    name varchar(200) not null,
    claim_condition varchar(500),
    description varchar(1000),
    coverage_type enum ('BAGGAGE_ASSISTANCE','BAGGAGE_DELAY','BAGGAGE_LOSS','DIVERTED_FLIGHT','EMERGENCY_ASSISTANCE','FREE_DATE_CHANGE','MEDICAL_EMERGENCY','MISSED_CONNECTION','TRAVEL_DOCUMENT_LOSS','TRIP_CANCELLATION','TRIP_DELAY','ZERO_CANCELLATION') not null,
    primary key (id)
) engine=InnoDB;

create table meals (
    advance_booking_hours integer,
    available bit,
    default_price float(53),
    display_order integer,
    requires_advance_booking bit,
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16) not null,
    id binary(16) not null,
    code varchar(255) not null,
    dietary_restriction varchar(255),
    image_url varchar(255),
    ingredients varchar(255),
    meal_type varchar(255),
    name varchar(255),
    primary key (id)
) engine=InnoDB;

create index idx_fca_ancillary 
   on flight_cabin_ancillary (ancillary_id);

alter table flight_cabin_ancillary 
   add constraint uk_fca_flight_cabin_ancillary unique (flight_id, cabin_class_id, ancillary_id);

create index idx_flight_meal_meal_id 
   on flight_meal (meal_id);

create index idx_flight_meal_flight_id 
   on flight_meal (flight_id);

alter table flight_meal 
   add constraint uk_flight_meal_flight_meal unique (flight_id, meal_id);

create index idx_insurance_coverage_ancillary 
   on insurance_coverages (ancillary_id);

create index idx_meals_airline_id 
   on meals (airline_id);
