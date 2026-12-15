# Database Schema

PostgreSQL 16, managed by Flyway (`backend/src/main/resources/db/migration`). Hibernate validates the mapping at startup (`ddl-auto: validate`). Every user-owned row is scoped by `player_id`, either directly or through its parent.

| Migration | Purpose |
|---|---|
| V1__initial_schema.sql | All tables below |
| V2__seed_local_player.sql | Seeds the single local player and their settings |
| V3__engine_lines.sql | `move_evaluation.engine_lines`: Stockfish's top 3 lines per position |
| V4__auth.sql | Accounts (`app_user`) and login sessions (`spring_session`, `spring_session_attributes`) |

## Tables

### Accounts
| Table | Columns (key) | Notes |
|---|---|---|
| `app_user` | id, email, password_hash, **player_id** → profile, created_at, last_login_at | Email unique and stored lower-case (check constraint); password only as a BCrypt hash; `UNIQUE(player_id)`: one profile per account. The first account takes over the pre-account profile |
| `spring_session` | primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time, principal_name | Spring Session JDBC; expired rows are cleaned up by Spring Session |
| `spring_session_attributes` | session_primary_id → spring_session, attribute_name, attribute_bytes | Holds the serialised login (user id, player id, email; no secrets) |

### Profile
| Table | Columns (key) | Notes |
|---|---|---|
| `player_profile` | id, display_name, rating, rating_type, created_at, updated_at | One per account (one in single-player mode) |
| `player_alias` | id, player_id → profile, username | Unique on `(player_id, lower(username))`; used to detect the player's side |
| `player_settings` | player_id (PK), explanation_level, coach_verbosity, analysis_depth, show_coordinates, auto_analyze | |

### Games
| Table | Columns (key) | Notes |
|---|---|---|
| `pgn_import` | id, player_id, file_name, games_found, games_imported, duplicates, failed, error_summary, created_at | Import history |
| `game` | id, player_id, import_id, white/black name+elo, **player_color** (WHITE/BLACK/null), result, game_date, raw_date, event, site, time_control, base_time_seconds, increment_seconds, eco, opening_name, opening_source (PGN/INFERRED), termination, ply_count, has_clock_data, pgn, **dedup_hash** | `UNIQUE(player_id, dedup_hash)` prevents duplicates |
| `game_move` | id, game_id, ply, san, uci, fen_before, fen_after, clock_ms | `UNIQUE(game_id, ply)`; clock only when trusted |

### Analysis
| Table | Columns (key) | Notes |
|---|---|---|
| `analysis_job` | id, player_id, game_id, status (QUEUED/RUNNING/DONE/FAILED), depth, progress_done/total, error, timestamps | Persistent queue |
| `game_analysis` | id, game_id (unique), engine_name, depth, multi_pv, white_accuracy, black_accuracy | One current analysis per game |
| `move_evaluation` | id, analysis_id, ply, color, eval_before_cp/mate_before, eval_after_cp/mate_after (White's point of view), best_move_uci, best_line, second_move_uci, second_eval_cp/second_mate, win_before, win_after, win_loss, accuracy, classification, critical | `mate = 0` marks a finished checkmate (sign in cp) |

### Player intelligence
| Table | Columns (key) | Notes |
|---|---|---|
| `move_feature` | id, player_id, game_id, move_evaluation_id (unique), ply, phase, piece, classification, win_loss, tags (CSV), threat_piece, faced_threat, faced_threat_piece, clock_ms, time_pressure | One row per analysed player move |
| `weakness_pattern` | id, player_id, code, category, title, description, phase, piece, occurrences, distinct_games, opportunities, rate, baseline_rate, confidence, status, first/last_seen_game_id and date, detected_at, updated_at | `UNIQUE(player_id, code)` |
| `weakness_evidence` | id, pattern_id, move_feature_id, game_id, ply | Links patterns to supporting positions |
| `weakness_snapshot` | id, player_id, pattern_code, title, computed_at, games_analyzed, occurrences, opportunities, rate, confidence, status | Written on every recompute |

### Training
| Table | Columns (key) | Notes |
|---|---|---|
| `puzzle` | id, player_id, game_id, ply, fen, solution (UCI line), player_moves, theme, tags, phase, piece, threat_piece, source_classification, played_move_uci, validated_depth | `UNIQUE(player_id, game_id, ply)` |
| `puzzle_attempt` | id, puzzle_id, player_id, attempted_at, solved, revealed, moves, time_ms | |

### Coach
| Table | Columns (key) | Notes |
|---|---|---|
| `coach_conversation` | id, player_id, game_id (nullable, set null on delete), title, timestamps | |
| `coach_message` | id, conversation_id, role (user/assistant), content, focus_ply, model, created_at | |

## Cascades

Deleting a game cascades to its moves, jobs, analysis, evaluations, features, evidence and puzzles (and their attempts). The profile is then recomputed. Deleting the player profile cascades to everything.
