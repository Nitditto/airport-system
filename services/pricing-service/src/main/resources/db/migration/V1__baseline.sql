-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table baggage_policies (
    cabin_baggage_max_dimension integer,
    cabin_baggage_max_weight float(53),
    cabin_baggage_pieces integer,
    cabin_baggage_weight_per_piece float(53),
    check_in_baggage_max_weight float(53),
    check_in_baggage_pieces integer,
    check_in_baggage_weight_per_piece float(53),
    extra_baggage_allowance bit,
    free_checked_bags_allowance integer,
    priority_baggage bit,
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16),
    fare_id binary(16) not null,
    id binary(16) not null,
    description varchar(255),
    name varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create table fare_rules (
    cancellation_fee float(53),
    change_deadline_hours integer,
    change_fee float(53),
    is_changeable bit,
    is_refundable bit,
    refund_deadline_days integer,
    created_at datetime(6) not null,
    updated_at datetime(6),
    airline_id binary(16),
    fare_id binary(16) not null,
    id binary(16) not null,
    rule_name varchar(255),
    primary key (id)
) engine=InnoDB;

create table fares (
    advance_set_selection bit,
    airline_fees float(53),
    airport_transfer bit not null,
    base_fare float(53) not null,
    complimentary_beverages bit not null,
    complimentary_meals bit not null,
    current_price float(53) not null,
    extra_seat_space bit,
    fast_track_security bit not null,
    free_date_change bit,
    full_refund bit not null,
    guaranteed_seat_together bit,
    in_flight_entertainment bit not null,
    in_flight_internet bit not null,
    lounge_access bit not null,
    partial_refund bit not null,
    preferred_seat_choice bit,
    premium_meal_choice bit not null,
    priority_boarding bit not null,
    priority_checkin bit not null,
    rbd_code varchar(1) not null,
    taxed_and_fees float(53),
    created_at datetime(6) not null,
    updated_at datetime(6),
    cabin_class_id binary(16) not null,
    flight_id binary(16) not null,
    id binary(16) not null,
    fare_label varchar(255),
    name varchar(255) not null,
    cabin_class enum ('BUSINESS','ECONOMY','FIRST','PREMIUM_ECONOMY'),
    primary key (id)
) engine=InnoDB;

create index idx_baggage_policies_airline 
   on baggage_policies (airline_id);

alter table baggage_policies 
   add constraint UK1lbpkmfrho2eb36xo0ouywl1w unique (fare_id);

create index idx_fare_rules_airline 
   on fare_rules (airline_id);

alter table fare_rules 
   add constraint UKdo45693odksp1byrcdc759uah unique (fare_id);

create index idx_fare_flight_cabin 
   on fares (flight_id, cabin_class_id);
