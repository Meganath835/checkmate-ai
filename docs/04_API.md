# API Reference

Base path `/api` (backend `127.0.0.1:8085`, proxied by the frontend at `localhost:3100/api`). JSON everywhere except the upload.

**Errors** always use one envelope: `{ "status", "code", "message", "details": [], "timestamp" }`. Common codes: `VALIDATION_FAILED`, `NOT_FOUND`, `NOT_ANALYZED`, `INVALID_FILE_TYPE`, `EMPTY_FILE`, `NO_GAMES_FOUND`, `TOO_MANY_GAMES`, `FILE_TOO_LARGE`, `ENGINE_UNAVAILABLE`, `INVALID_MOVES`, `COACH_NOT_CONFIGURED`, `COACH_AUTH_FAILED`, `COACH_RATE_LIMITED`, `COACH_PROVIDER_ERROR`, `COACH_DECLINED`.

## Profile & settings
| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/profile` | | `{id, displayName, rating, ratingType, usernames[]}` |
| PUT | `/profile` | `{displayName, rating?(100–3500), ratingType?, usernames[≤10]}` | profile |
| GET | `/settings` | | `{explanationLevel, coachVerbosity, analysisDepth, showCoordinates, autoAnalyze}` |
| PUT | `/settings` | same (depth 10–22) | settings |

## Import & games
| Method | Path | Body / params | Returns |
|---|---|---|---|
| POST | `/imports` | multipart `file` (.pgn/.txt ≤5 MB), `username?` | `{importId, gamesFound, imported, duplicates, failed, unresolvedSide, importedGameIds[], errors[]}` (201) |
| GET | `/imports` | | last 20 imports |
| GET | `/games` | `filter=ALL\|ANALYZED\|NOT_ANALYZED\|NEEDS_SIDE`, `q`, `page`, `size≤100` | `{items: GameSummary[], page, size, total}` |
| GET | `/games/{id}` | | `{summary, event, site, termination, openingSource, baseTimeSeconds, incrementSeconds, startFen, moves[], pgn}` |
| PATCH | `/games/{id}` | `{playerColor: WHITE\|BLACK}` | summary (profile rebuild runs in background) |
| DELETE | `/games/{id}` | | 204 |

`GameSummary` includes `analysisStatus` (NONE/QUEUED/RUNNING/DONE/FAILED), `playerAccuracy`, and the player's `inaccuracies`, `mistakes` and `blunders`.

## Engine & analysis
| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/engine/status` | | `{available, name, message}` |
| POST | `/analysis/jobs` | `{gameIds[], force}` | `{queued, skipped, jobIds[]}` (503 `ENGINE_UNAVAILABLE` without Stockfish) |
| POST | `/analysis/jobs/pending` | | queue every unanalysed game |
| GET | `/analysis/jobs` | `active=true\|false` | jobs with progress |
| GET | `/games/{id}/analysis` | | `{engineName, depth, white/black {accuracy, counts}, initialEvalCp, moves: MoveAnalysis[], thresholds}`; 404 `NOT_ANALYZED` |

`MoveAnalysis`: `ply, color, san, uci, fenBefore, fenAfter, evalBeforeCp, mateBefore, evalAfterCp, mateAfter` (White's point of view), `bestMoveUci, bestMoveSan, bestLineSan[], secondMoveSan, winBefore, winAfter, winLoss, accuracy, classification, critical`.

## Player intelligence
| Method | Path | Returns |
|---|---|---|
| GET | `/intelligence` | `{gamesImported, gamesAnalyzed, gamesNeedingSide, movesAnalyzed, avgAccuracy, errorsPer100, blundersPer100, established[], emerging[], phases[], pieces[], timePressure\|null, lastUpdated}` |
| GET | `/intelligence/patterns/{id}` | `{pattern, evidence[] (game, ply, move, best move, classification, tags…), history[] (snapshots)}` |

## Training
| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/training/overview` | | totals, solve rate, due count, next puzzle, recommendations per weakness |
| GET | `/training/puzzles` | `pattern?`, `theme?=TACTICAL\|POSITIONAL` | prioritised deck |
| GET | `/training/puzzles/{id}` | | puzzle **without** its solution |
| POST | `/training/puzzles/{id}/check` | `{moves: uci[] (line so far, ends on your move), timeMs}` | `{status: CONTINUE\|SOLVED\|INCORRECT, opponentReplyUci?, solutionSan? (when finished)}` |
| POST | `/training/puzzles/{id}/reveal` | `{timeMs}` | solution; records a failed attempt |

## Coach
| Method | Path | Body | Returns |
|---|---|---|---|
| GET | `/coach/status` | | `{configured, model, provider}` |
| GET/POST | `/coach/conversations` | `{gameId?, title?}` | list / created conversation |
| GET/DELETE | `/coach/conversations/{id}` | | conversation with messages / 204 |
| POST | `/coach/conversations/{id}/messages` | `{content (1–4000), focusPly?}` | `{userMessage, reply}`; both stored only on success |

## Progress & dashboard
| Method | Path | Returns |
|---|---|---|
| GET | `/progress` | `{gamesAnalyzed, gameTrend[], weaknesses[] (earlier vs recent + trend), puzzles, profileHistory[], method}` |
| GET | `/dashboard` | profile, counts, recent games, top weaknesses, training snapshot, trend, engine and coach status |
