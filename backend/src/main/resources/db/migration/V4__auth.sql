-- Accounts. Each user owns exactly one player profile; every player-owned table
-- already carries player_id, so no existing table changes.
-- Passwords are stored only as BCrypt hashes. Emails are stored lower-cased.
create table app_user (
    id            bigserial primary key,
    email         varchar(254) not null,
    password_hash varchar(100) not null,
    player_id     bigint       not null references player_profile (id) on delete cascade,
    created_at    timestamptz  not null default now(),
    last_login_at timestamptz,
    constraint ux_app_user_email unique (email),
    constraint ux_app_user_player unique (player_id),
    constraint ck_app_user_email_lower check (email = lower(email))
);

-- Login sessions (Spring Session JDBC, schema copied from spring-session-jdbc's
-- schema-postgresql.sql so Flyway owns every table).
create table spring_session (
    primary_id            char(36)     not null,
    session_id            char(36)     not null,
    creation_time         bigint       not null,
    last_access_time      bigint       not null,
    max_inactive_interval int          not null,
    expiry_time           bigint       not null,
    principal_name        varchar(100),
    constraint spring_session_pk primary key (primary_id)
);
create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id)
        references spring_session (primary_id) on delete cascade
);
