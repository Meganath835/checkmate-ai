-- Printable scoresheet templates designed by a player (layout settings as JSON).
create table scoresheet_template (
    id         bigserial primary key,
    player_id  bigint       not null references player_profile (id) on delete cascade,
    name       varchar(60)  not null,
    config     text         not null,
    created_at timestamptz  not null,
    updated_at timestamptz  not null
);

create index ix_scoresheet_template_player on scoresheet_template (player_id, updated_at desc);
