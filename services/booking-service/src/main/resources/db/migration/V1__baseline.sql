-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table booking_lookup_tokens (
    created_at datetime(6) not null,
    expires_at datetime(6) not null,
    updated_at datetime(6),
    used_at datetime(6),
    booking_id binary(16) not null,
    id binary(16) not null,
    token_hash varchar(64) not null,
    primary key (id)
) engine=InnoDB;

create table booking_outbox (
    attempts integer not null,
    refund_amount float(53),
    created_at datetime(6) not null,
    published_at datetime(6),
    updated_at datetime(6),
    booking_id binary(16) not null,
    event_id binary(16) not null,
    id binary(16) not null,
    last_error varchar(500),
    booking_status varchar(20) not null,
    kind varchar(30),
    refund_status varchar(20),
    status varchar(20) not null,
    primary key (id)
) engine=InnoDB;

create table bookings (
    fare_cancellation_fee float(53),
    fare_refund_deadline_days integer,
    fare_refundable bit,
    flexible_ticket bit not null,
    ticket_issued bit not null,
    total_amount float(53),
    created_at datetime(6) not null,
    ticket_time_limit datetime(6),
    updated_at datetime(6),
    airline_id binary(16),
    fare_id binary(16),
    flight_id binary(16) not null,
    flight_instance_id binary(16) not null,
    id binary(16) not null,
    payment_booking_id binary(16),
    payment_id binary(16),
    trip_id binary(16),
    user_id binary(16) not null,
    ancillary_ids varchar(2000),
    meal_ids varchar(2000),
    seat_instance_ids varchar(2000),
    booking_reference varchar(255) not null,
    email varchar(255),
    phone varchar(255),
    booking_status enum ('CANCELLED','CONFIRMED','EXPIRED','PENDING'),
    cabin_class_type enum ('BUSINESS','ECONOMY','FIRST','PREMIUM_ECONOMY'),
    primary key (id)
) engine=InnoDB;

create table cancelled_flight_instances (
    completed_at datetime(6),
    created_at datetime(6) not null,
    updated_at datetime(6),
    flight_instance_id binary(16) not null,
    id binary(16) not null,
    primary key (id)
) engine=InnoDB;

create table idempotency_records (
    claimed_at datetime(6) not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    id binary(16) not null,
    user_id binary(16) not null,
    request_hash varchar(64) not null,
    idempotency_key varchar(100) not null,
    response_body TEXT,
    status enum ('COMPLETED','IN_PROGRESS') not null,
    primary key (id)
) engine=InnoDB;

create table passengers (
    date_of_birth date not null,
    is_active bit,
    created_at datetime(6) not null,
    updated_at datetime(6),
    version bigint,
    booking_id binary(16) not null,
    id binary(16) not null,
    primary_user_id binary(16),
    email varchar(255),
    first_name varchar(255) not null,
    last_name varchar(255) not null,
    nationality varchar(255),
    phone varchar(255),
    gender enum ('FEMALE','MALE','OTHER') not null,
    primary key (id)
) engine=InnoDB;

create table seat_change_orders (
    amount float(53) not null,
    created_at datetime(6) not null,
    expires_at datetime(6),
    updated_at datetime(6),
    booking_id binary(16) not null,
    from_seat_instance_id binary(16) not null,
    id binary(16) not null,
    to_seat_instance_id binary(16) not null,
    user_id binary(16) not null,
    status varchar(20) not null,
    primary key (id)
) engine=InnoDB;

create table tickets (
    created_at datetime(6) not null,
    issued_at datetime(6),
    updated_at datetime(6),
    booking_id binary(16) not null,
    id binary(16) not null,
    passenger_id binary(16) not null,
    seat_instance_id binary(16),
    ticket_number varchar(255) not null,
    ticket_status enum ('BOARDED','BOOKED','CANCELLED','CHECKED_IN','EXPIRED','REFUNDED','USED'),
    primary key (id)
) engine=InnoDB;

create index idx_booking_lookup_booking_created 
   on booking_lookup_tokens (booking_id, created_at);

alter table booking_lookup_tokens 
   add constraint idx_booking_lookup_token_hash unique (token_hash);

create index idx_booking_outbox_status_created_at 
   on booking_outbox (status, created_at);

create index idx_booking_outbox_booking_created_at 
   on booking_outbox (booking_id, created_at);

alter table booking_outbox 
   add constraint UKbf9u45w1chetnbca0yefrh4c4 unique (event_id);

create index idx_booking_user_id 
   on bookings (user_id);

create index idx_booking_flight_id 
   on bookings (flight_id);

create index idx_booking_flight_instance_id 
   on bookings (flight_instance_id);

create index idx_booking_airline_id 
   on bookings (airline_id);

create index idx_booking_fare_id 
   on bookings (fare_id);

create index idx_booking_status 
   on bookings (booking_status);

create index idx_booking_status_created_at 
   on bookings (booking_status, created_at);

create index idx_booking_created_at 
   on bookings (created_at);

create index idx_booking_trip_id 
   on bookings (trip_id);

alter table bookings 
   add constraint UKe92mgyq35mdeo8gc1un2o6uk0 unique (booking_reference);

create index idx_cancelled_flight_completed_at 
   on cancelled_flight_instances (completed_at);

alter table cancelled_flight_instances 
   add constraint idx_cancelled_flight_instance_id unique (flight_instance_id);

alter table idempotency_records 
   add constraint uk_idempotency_user_key unique (user_id, idempotency_key);

create index idx_passenger_booking_id 
   on passengers (booking_id);

create index idx_passenger_primary_user_id 
   on passengers (primary_user_id);

create index idx_seat_change_booking_status 
   on seat_change_orders (booking_id, status);

create index idx_ticket_booking_id 
   on tickets (booking_id);

create index idx_ticket_passenger_id 
   on tickets (passenger_id);

alter table tickets 
   add constraint UK4ks48wgrew48dpkh0wd1rbe2b unique (ticket_number);
