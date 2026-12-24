# API Reference

Base path `/api` (backend `127.0.0.1:8085`, proxied by the frontend at `localhost:3100/api`). JSON everywhere except the upload.

**Errors** always use one envelope: `{ "status", "code", "message", "details": [], "timestamp" }`. Common codes: `UNAUTHENTICATED` (401), `CSRF_INVALID` (403), `INVALID_CREDENTIALS` (401), `TOO_MANY_ATTEMPTS` (429), `EMAIL_TAKEN` (409), `VALIDATION_FAILED`, `NOT_FOUND`, `NOT_ANALYZED`, `INVALID_FILE_TYPE`, `EMPTY_FILE`, `NO_GAMES_FOUND`, `TOO_MANY_GAMES`, `FILE_TOO_LARGE`, `ENGINE_UNAVAILABLE`, `INVALID_MOVES`, `COACH_NOT_CONFIGURED`, `COACH_AUTH_FAILED`, `COACH_RATE_LIMITED`, `COACH_PROVIDER_ERROR`, `COACH_DECLINED`, `COACH_BUSY`, `COACH_TIMEOUT`, `COACH_MODEL_NOT_FOUND`.

## Accounts

Every endpoint below needs a logged-in session **except** `POST /auth/register`, `POST /auth/login`, `GET /auth/csrf` and `GET /engine/status`. Without one the answer is `401 UNAUTHENTICATED`. Every query is scoped to the logged-in user's player: another user's ids answer `404`, exactly like ids that don't exist.

- **Session:** an HttpOnly, `SameSite=Lax` cookie `CHECKMATE_SESSION`, stored in PostgreSQL (`spring_session`), expiring after `SESSION_TIMEOUT` (default 7 days) without use. The id changes at login.
- **CSRF:** every `POST`/`PUT`/`PATCH`/`DELETE` must send the value of the readable `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header, otherwise `403 CSRF_INVALID`. The token is replaced at login and logout; `GET /auth/csrf` returns a fresh one.
- **Single-player mode:** with `AUTH_ENABLED=false` nothing needs a login, there is no CSRF check, and the `/auth/*` endpoints don't exist (404). One local player owns all data, as before accounts.

| Method | Path | Body | Returns |
|---|---|---|---|
| POST | `/auth/register` | `{email, password (8–72 bytes), displayName (≤80)}` | `{email, displayName, playerId}` (201) and logs in; `409 EMAIL_TAKEN`. The first account takes over the profile that existed before accounts, with its data |
| POST | `/auth/login` | `{email, password}` | `{email, displayName, playerId}`; `401 INVALID_CREDENTIALS` (same answer for unknown email and wrong password); `429 TOO_MANY_ATTEMPTS` after 5 failures for that email, for 15 minutes |
| POST | `/auth/logout` | | 204 |
| GET | `/auth/me` | | `{email, displayName, playerId}` or 401 |
| GET | `/auth/csrf` | | `{headerName, token}` |

Emails are trimmed and compared case-insensitively. Passwords are stored only as BCrypt hashes.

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

## Scoresheet scanning
A photo of a handwritten scoresheet is read by the reader chosen with `SCORESHEET_PROVIDER` (behind the `ScoresheetReader` interface): `paddle` (default) sends it to the local OCR service (`ocr-service/`, OpenCV + PaddleOCR, a few seconds; player names, date and result are not read and stay empty), `gemini` sends it to Google Gemini. It is then checked move by move against the rules of chess, and returned as a **draft**: nothing is saved. The confirmed `pgn` is then sent to `POST /imports` like any other game. The photo is not stored.

| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/scoresheets/status` | | `{configured, provider, model, maxImageMb}` (never the key) |
| POST | `/scoresheets/read` | multipart `file`: JPG, PNG, WEBP or HEIC (HEIC with `gemini` only) photo ≤10 MB (type checked from the bytes) | `Draft` |
| POST | `/scoresheets/validate` | `{headers?, moves: [{text, unclear}] (≤600)}`: the player's edited move list; `unclear: true` keeps an unconfirmed move flagged | `Draft` |

`Draft` = `{headers: {white, black, event, date, result}, moves[], counts: {ok, corrected, unclear, unchecked}, complete, pgn, provider, model}`.
Each move: `{ply, moveNumber, side, read, san, uci, fenBefore, status, candidates[], note}` where `status` is
- `OK`: legal as written (long algebraic like `e2-e4`, `0-0` and lowercase piece letters are accepted);
- `CORRECTED`: not legal as read, but exactly one legal move looks like it (handwriting look-alikes such as 6/b, 1/l, 5/S cost less); that move is used;
- `UNCLEAR`: several legal moves look alike, the piece is ambiguous (`Nd2` when both knights can go), the reader was unsure, or nothing legal is close (`san` is then null); `candidates` holds up to 3 suggestions;
- `UNCHECKED`: comes after a move that could not be resolved (or after checkmate), so it can't be checked yet.

`complete` is true when every move is OK or CORRECTED; `pgn` then holds the whole game, otherwise the moves up to the first unresolved one.
Errors: `SCAN_NOT_CONFIGURED` (503, no `GEMINI_API_KEY` / `OCR_SERVICE_URL`), `UNSUPPORTED_IMAGE` (415), `FILE_TOO_LARGE` (413), `NOT_A_SCORESHEET` (422), `SCAN_LIMIT_REACHED` (429, `SCAN_MAX_PER_HOUR` per player, default 30), `SCAN_RATE_LIMITED` (429, Gemini quota), `SCAN_AUTH_FAILED` / `SCAN_MODEL_NOT_FOUND` (503), `SCAN_TIMEOUT` (504), `SCAN_DECLINED` / `SCAN_INCOMPLETE` (422), `SCAN_PROVIDER_ERROR` / `SCAN_UNREACHABLE` (502; with `paddle`, `SCAN_UNREACHABLE` means the OCR service isn't running). With `paddle`, a photo where no move table is found answers `NOT_A_SCORESHEET` with advice on retaking it, and `SCAN_AUTH_FAILED` means `OCR_SERVICE_TOKEN` differs between the backend and the service.

## Scoresheet templates
Printable scoresheets a player designs. Each PDF has an ArUco marker in every corner and a QR code describing the layout, so the OCR service reads a photo of it box by box (see `ocr-service/README.md`).

| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/scoresheet-templates` | | `Template[]`, newest first |
| GET | `/scoresheet-templates/defaults` | | `TemplateConfig` to start from |
| POST | `/scoresheet-templates` | `{name (1–60), config}` | `Template` (201); `409 TOO_MANY_TEMPLATES` above 30 |
| GET/PUT/DELETE | `/scoresheet-templates/{id}` | PUT: `{name, config}` | `Template` / 204 |
| POST | `/scoresheet-templates/pdf` | `TemplateConfig`, `download=true\|false` | `application/pdf` (inline by default): the live preview |
| GET | `/scoresheet-templates/{id}/pdf` | `download=true\|false` (default true) | `application/pdf` named after the template |

`TemplateConfig` = `{title (≤60, default "Chess scoresheet"), moves: 40|60|80|100, columns: 1|2|3, fields: ("EVENT"|"ROUND"|"BOARD"|"DATE"|"WHITE"|"BLACK"|"WHITE_RATING"|"BLACK_RATING"|"TIME_CONTROL"|"RESULT")[], notes, signatures, logo}`; missing values get the defaults (`logo` true: a logo box at the top left showing the Checkmate AI crown as a placeholder). `Template` = `{id, name, config, createdAt, updatedAt}`.
Errors: `INVALID_TEMPLATE` (400: unknown choice, title too long, no name), `LAYOUT_TOO_TIGHT` (422: rows would be under 14 pt ≈ 5 mm; the message says what to change). Another player's template answers 404.

## Engine & analysis
| Method | Path | Body / params | Returns |
|---|---|---|---|
| GET | `/engine/status` | | `{available, name, message}` (no login needed) |
| POST | `/engine/evaluate` | `{fen}` | `{cp, mate, bestMove, depth}` from White's point of view, depth 14; `400 INVALID_FEN` |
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
| POST | `/training/puzzles/{id}/check` | `{moves: uci[] (line so far, ends on your move), timeMs}` | `{status: CONTINUE\|SOLVED\|INCORRECT, opponentReplyUci?, solutionUci/San?, lineUci/San?}`; when finished, `line*` is the solution followed by Stockfish's best continuation (up to 10 half-moves) |
| POST | `/training/puzzles/{id}/reveal` | `{timeMs}` | same as a finished check; records a failed attempt |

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
