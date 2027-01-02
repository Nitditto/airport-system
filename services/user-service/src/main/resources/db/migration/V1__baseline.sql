-- Schema khởi điểm. Database đã có sẵn được baseline ở version 1 nên không chạy file này.

create table audit_events (
    created_at datetime(6) not null,
    occurred_at datetime(6) not null,
    updated_at datetime(6),
    actor_id binary(16) not null,
    airline_id binary(16),
    event_id binary(16) not null,
    id binary(16) not null,
    resource_id binary(16),
    resource_type varchar(48) not null,
    action varchar(64) not null,
    detail text,
    actor_role enum ('ROLE_AIRLINE_OWNER','ROLE_AIRLINE_STAFF','ROLE_SYSTEM_ADMIN','ROLE_USER') not null,
    primary key (id)
) engine=InnoDB;

create table password_reset_tokens (
    created_at datetime(6) not null,
    expires_at datetime(6) not null,
    updated_at datetime(6),
    used_at datetime(6),
    id binary(16) not null,
    user_id binary(16) not null,
    token_hash varchar(64) not null,
    primary key (id)
) engine=InnoDB;

create table refresh_tokens (
    token_version integer not null,
    created_at datetime(6) not null,
    expires_at datetime(6) not null,
    revoked_at datetime(6),
    updated_at datetime(6),
    id binary(16) not null,
    user_id binary(16) not null,
    token_hash varchar(64) not null,
    primary key (id)
) engine=InnoDB;

create table saved_passengers (
    date_of_birth date not null,
    created_at datetime(6) not null,
    updated_at datetime(6),
    phone varchar(10),
    id binary(16) not null,
    user_id binary(16) not null,
    nationality varchar(60),
    first_name varchar(100) not null,
    last_name varchar(100) not null,
    email varchar(255),
    gender varchar(16) not null,
    primary key (id)
) engine=InnoDB;

create table users (
    must_change_password boolean default false not null,
    role tinyint not null,
    token_version int default 0 not null,
    created_at datetime(6) not null,
    last_login datetime(6),
    updated_at datetime(6),
    airline_id binary(16),
    id binary(16) not null,
    email varchar(255) not null,
    full_name varchar(255) not null,
    password varchar(255) not null,
    phone varchar(255),
    status varchar(16) default 'ACTIVE' not null,
    primary key (id)
) engine=InnoDB;

create index idx_audit_events_actor 
   on audit_events (actor_id);

create index idx_audit_events_resource 
   on audit_events (resource_type, resource_id);

create index idx_audit_events_action 
   on audit_events (action);

create index idx_audit_events_occurred_at 
   on audit_events (occurred_at);

alter table audit_events 
   add constraint uk_audit_events_event_id unique (event_id);

create index idx_password_reset_user_created 
   on password_reset_tokens (user_id, created_at);

alter table password_reset_tokens 
   add constraint idx_password_reset_token_hash unique (token_hash);

create index idx_refresh_token_user_id 
   on refresh_tokens (user_id);

alter table refresh_tokens 
   add constraint idx_refresh_token_hash unique (token_hash);

create index idx_saved_passenger_user_created 
   on saved_passengers (user_id, created_at);

create index idx_users_role_status 
   on users (role, status);

create index idx_users_airline_role 
   on users (airline_id, role);

alter table users 
   add constraint UK6dotkott2kjsp8vw4d0m25fb7 unique (email);
