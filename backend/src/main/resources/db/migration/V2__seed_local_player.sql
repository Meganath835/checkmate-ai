-- MVP runs without authentication: a single local player profile owns all data.
-- The application resolves "the current player" through CurrentPlayerProvider,
-- so replacing this with authenticated users later does not affect other modules.
insert into player_profile (display_name) values ('Local Player');
insert into player_settings (player_id) select id from player_profile where display_name = 'Local Player';
