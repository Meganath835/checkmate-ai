-- Checkmate AI initial schema.
-- Every user-owned table carries player_id so that multi-user authentication
-- can be added later without restructuring data.

-- ---------------------------------------------------------------- profile
create table player_profile (
    id           bigserial primary key,
    display_name varchar(80)  not null,
    rating       integer,
    rating_type  varchar(20),
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now()
);

create table player_alias (
    id        bigserial primary key,
    player_id bigint      not null references player_profile (id) on delete cascade,
    username  varchar(80) not null
);
create unique index ux_player_alias_username on player_alias (player_id, lower(username));

create table player_settings (
    player_id         bigint primary key references player_profile (id) on delete cascade,
    explanation_level varchar(20) not null default 'INTERMEDIATE',
    coach_verbosity   varchar(20) not null default 'BALANCED',
    analysis_depth    integer     not null default 16,
    show_coordinates  boolean     not null default true,
    auto_analyze      boolean     not null default true
);

-- ---------------------------------------------------------------- games
create table pgn_import (
    id             bigserial primary key,
    player_id      bigint       not null references player_profile (id) on delete cascade,
    file_name      varchar(255) not null,
    games_found    integer      not null,
    games_imported integer      not null,
    duplicates     integer      not null,
    failed         integer      not null,
    error_summary  text,
    created_at     timestamptz  not null default now()
);
create index ix_pgn_import_player on pgn_import (player_id, created_at desc);

create table game (
    id                bigserial primary key,
    player_id         bigint       not null references player_profile (id) on delete cascade,
    import_id         bigint       references pgn_import (id) on delete set null,
    white_name        varchar(120),
    black_name        varchar(120),
    white_elo         integer,
    black_elo         integer,
    player_color      varchar(5),
    result            varchar(8)   not null,
    game_date         date,
    raw_date          varchar(20),
    event             varchar(200),
    site              varchar(200),
    time_control      varchar(40),
    base_time_seconds integer,
    increment_seconds integer,
    eco               varchar(3),
    opening_name      varchar(200),
    opening_source    varchar(10),
    termination       varchar(120),
    ply_count         integer      not null,
    has_clock_data    boolean      not null,
    pgn               text         not null,
    dedup_hash        varchar(64)  not null,
    created_at        timestamptz  not null default now(),
    constraint ux_game_dedup unique (player_id, dedup_hash)
);
create index ix_game_player on game (player_id, created_at desc);

create table game_move (
    id         bigserial primary key,
    game_id    bigint       not null references game (id) on delete cascade,
    ply        integer      not null,
    san        varchar(12)  not null,
    uci        varchar(6)   not null,
    fen_before varchar(100) not null,
    fen_after  varchar(100) not null,
    clock_ms   bigint,
    constraint ux_game_move unique (game_id, ply)
);

-- ---------------------------------------------------------------- analysis
create table analysis_job (
    id             bigserial primary key,
    player_id      bigint      not null references player_profile (id) on delete cascade,
    game_id        bigint      not null references game (id) on delete cascade,
    status         varchar(10) not null,
    depth          integer     not null,
    progress_done  integer     not null default 0,
    progress_total integer     not null default 0,
    error          text,
    created_at     timestamptz not null default now(),
    started_at     timestamptz,
    finished_at    timestamptz
);
create index ix_analysis_job_status on analysis_job (status);
create index ix_analysis_job_game on analysis_job (game_id, created_at desc);

create table game_analysis (
    id             bigserial primary key,
    game_id        bigint      not null unique references game (id) on delete cascade,
    engine_name    varchar(80) not null,
    depth          integer     not null,
    multi_pv       integer     not null,
    white_accuracy double precision,
    black_accuracy double precision,
    created_at     timestamptz not null default now()
);

create table move_evaluation (
    id               bigserial primary key,
    analysis_id      bigint       not null references game_analysis (id) on delete cascade,
    ply              integer      not null,
    color            varchar(5)   not null,
    eval_before_cp   integer,
    mate_before      integer,
    eval_after_cp    integer,
    mate_after       integer,
    best_move_uci    varchar(6),
    best_line        varchar(400),
    second_move_uci  varchar(6),
    second_eval_cp   integer,
    second_mate      integer,
    win_before       double precision not null,
    win_after        double precision not null,
    win_loss         double precision not null,
    accuracy         double precision not null,
    classification   varchar(12)   not null,
    critical         boolean       not null,
    constraint ux_move_evaluation unique (analysis_id, ply)
);

-- ---------------------------------------------------------------- player intelligence
create table move_feature (
    id                 bigserial primary key,
    player_id          bigint        not null references player_profile (id) on delete cascade,
    game_id            bigint        not null references game (id) on delete cascade,
    move_evaluation_id bigint        not null unique references move_evaluation (id) on delete cascade,
    ply                integer       not null,
    phase              varchar(12)   not null,
    piece              varchar(8)    not null,
    classification     varchar(12)   not null,
    win_loss           double precision not null,
    tags               varchar(300)  not null default '',
    threat_piece       varchar(8),
    faced_threat       boolean       not null,
    faced_threat_piece varchar(8),
    clock_ms           bigint,
    time_pressure      boolean
);
create index ix_move_feature_player on move_feature (player_id, game_id);

create table weakness_pattern (
    id                bigserial primary key,
    player_id         bigint       not null references player_profile (id) on delete cascade,
    code              varchar(80)  not null,
    category          varchar(20)  not null,
    title             varchar(200) not null,
    description       text         not null,
    phase             varchar(12),
    piece             varchar(8),
    occurrences       integer      not null,
    distinct_games    integer      not null,
    opportunities     integer      not null,
    rate              double precision not null,
    baseline_rate     double precision,
    confidence        varchar(8)   not null,
    status            varchar(12)  not null,
    first_seen_game_id bigint,
    first_seen_date   date,
    last_seen_game_id bigint,
    last_seen_date    date,
    detected_at       timestamptz  not null default now(),
    updated_at        timestamptz  not null default now(),
    constraint ux_weakness_pattern unique (player_id, code)
);

create table weakness_evidence (
    id              bigserial primary key,
    pattern_id      bigint  not null references weakness_pattern (id) on delete cascade,
    move_feature_id bigint  not null references move_feature (id) on delete cascade,
    game_id         bigint  not null,
    ply             integer not null
);
create index ix_weakness_evidence_pattern on weakness_evidence (pattern_id);

create table weakness_snapshot (
    id             bigserial primary key,
    player_id      bigint       not null references player_profile (id) on delete cascade,
    pattern_code   varchar(80)  not null,
    title          varchar(200) not null,
    computed_at    timestamptz  not null default now(),
    games_analyzed integer      not null,
    occurrences    integer      not null,
    opportunities  integer      not null,
    rate           double precision not null,
    confidence     varchar(8)   not null,
    status         varchar(12)  not null
);
create index ix_weakness_snapshot_player on weakness_snapshot (player_id, computed_at);

-- ---------------------------------------------------------------- training
create table puzzle (
    id                     bigserial primary key,
    player_id              bigint       not null references player_profile (id) on delete cascade,
    game_id                bigint       not null references game (id) on delete cascade,
    ply                    integer      not null,
    fen                    varchar(100) not null,
    solution               varchar(80)  not null,
    player_moves           integer      not null,
    theme                  varchar(20)  not null,
    tags                   varchar(300) not null default '',
    phase                  varchar(12)  not null,
    piece                  varchar(8)   not null,
    threat_piece           varchar(8),
    source_classification  varchar(12)  not null,
    played_move_uci        varchar(6)   not null,
    validated_depth        integer      not null,
    created_at             timestamptz  not null default now(),
    constraint ux_puzzle_source unique (player_id, game_id, ply)
);

create table puzzle_attempt (
    id           bigserial primary key,
    puzzle_id    bigint      not null references puzzle (id) on delete cascade,
    player_id    bigint      not null references player_profile (id) on delete cascade,
    attempted_at timestamptz not null default now(),
    solved       boolean     not null,
    revealed     boolean     not null default false,
    moves        varchar(80) not null default '',
    time_ms      bigint
);
create index ix_puzzle_attempt_player on puzzle_attempt (player_id, attempted_at);

-- ---------------------------------------------------------------- coach
create table coach_conversation (
    id         bigserial primary key,
    player_id  bigint       not null references player_profile (id) on delete cascade,
    game_id    bigint       references game (id) on delete set null,
    title      varchar(200) not null,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now()
);

create table coach_message (
    id              bigserial primary key,
    conversation_id bigint      not null references coach_conversation (id) on delete cascade,
    role            varchar(10) not null,
    content         text        not null,
    focus_ply       integer,
    model           varchar(80),
    created_at      timestamptz not null default now()
);
create index ix_coach_message_conversation on coach_message (conversation_id, id);
