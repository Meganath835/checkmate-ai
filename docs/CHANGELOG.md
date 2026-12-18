# Changelog

## [Unreleased] — Scoresheet scanning

### Added
- **Scoresheet reading:** `POST /api/scoresheets/read` takes a photo of a handwritten scoresheet; Google Gemini transcribes it into structured JSON (players, event, date, result, numbered rows, per-move "unsure" flags) without correcting anything. Provider-neutral `ScoresheetReader` interface, so another model (Claude, a local Qwen-VL) can be swapped in.
- **Chess-rule correction (`MoveCorrector`):** replays the game and marks each move OK / CORRECTED / UNCLEAR / UNCHECKED, with up to 3 legal suggestions; handwriting-aware edit distance; accepts long algebraic, `0-0`, figurines and lowercase piece letters; flags under-specified moves and moves after checkmate.
- `POST /api/scoresheets/validate` re-checks an edited move list; `GET /api/scoresheets/status`.
- **Safety:** image type checked from the bytes (JPG/PNG/WEBP/HEIC), 10 MB limit, 90 s timeout, per-player hourly scan cap (`SCAN_MAX_PER_HOUR`), API key sent in a header and never returned, photo never stored, clear error codes for every Gemini failure.
- **Settings:** `GEMINI_API_KEY`, `GEMINI_MODEL` (default `gemini-3.5-flash`), `SCAN_MAX_PER_HOUR`. The backend now also reads an optional, git-ignored `.env` file in the project root (real environment variables still win).
- **Tests:** correction rules, Gemini request/response handling against a local fake server, and the full photo → draft → PGN import flow with accounts on (97 backend tests).

- **Review screen (Import → Scan scoresheet):** upload or take a photo (privacy note: the photo goes to Gemini and isn't stored); the photo sits beside the move list for comparison (with zoom); moves are coloured by status (yellow auto-corrected with the original reading, red to check, grey not yet checked); the first red move is opened automatically; fix a move by accepting a suggestion, typing it, or dragging a piece on a board showing the position before it (suggestions drawn as arrows); insert, delete, or add a missing last move; edit players, event, date and result; choose your side (pre-selected when a name matches your profile). Every edit is re-checked by the server and unconfirmed moves stay flagged. Import is enabled only when every move is legal; it then goes through the normal PGN import, sets your side, and analysis starts. Re-importing the same game reports it as already in the library.
- `/import?tab=scan` opens the scanner directly.

### Changed
- Upload limit raised to 10 MB for photos; PGN files keep their 5 MB limit.

## [0.2.0] — 2026-12-15 — Accounts

### Added
- **Accounts:** register, log in, log out and "who am I" endpoints (`/api/auth/*`); migration V4 (`app_user`, Spring Session tables).
- **Security:** every `/api` endpoint except register/login/CSRF/engine status needs a login (JSON 401); HttpOnly `SameSite=Lax` session cookie stored in PostgreSQL, 7-day idle timeout, new session id at login; double-submit CSRF token on every change; BCrypt password hashes; same answer for unknown email and wrong password; 5 failed logins lock an email for 15 minutes.
- **Per-user data:** `SessionPlayerProvider` scopes every request to the logged-in user's player; other users' ids answer 404. The first account takes over the existing pre-account profile and its data.
- **Frontend:** login and sign-up pages; auth gate on every app and Focus page (returns to the requested page after login, same-site paths only); automatic CSRF header and retry; redirect to login when a session ends; account box with logout in the sidebar; cached data cleared on login/logout.
- **Tests:** account flows over real HTTP (cookies, CSRF, lockout, takeover), single-player mode, and two-account isolation across games, analysis, patterns, puzzles and coach chats (72 backend tests).
- `AUTH_ENABLED=false` keeps the old single local player mode; `SESSION_TIMEOUT`, `SESSION_COOKIE_SECURE` settings.

### Not yet
- Email verification, password reset, sign-in with Google.

## [0.1.0] — 2026-12-06 — MVP

### Added
- **Foundation:** monorepo (`backend/`, `frontend/`, `docs/`); Docker Compose PostgreSQL 16; Flyway schema V1 and seeded local player V2; consistent JSON error envelope; `CurrentPlayerProvider` (local-player implementation, ready to swap for authentication).
- **Profile & settings:** display name, rating, chess usernames; explanation level, answer length, engine depth, auto-analyse, board coordinates.
- **PGN import:** multi-game parser (comments, variations, NAGs, `e.p.`, glued move numbers, `[%clk]`); legality validation by replay; metadata extraction; opening inference from the Lichess openings dataset (CC0); side detection from usernames; SHA-256 deduplication; file type, size and content validation; import history.
- **Stockfish analysis:** UCI process pool with timeouts; persistent job queue that resumes after restart; MultiPV 2 for every position; win-probability classification (thresholds 5/10/15); accuracy; critical positions; best lines in SAN; no data stored when the engine fails.
- **Player Intelligence Engine:** rule-based tags (hung piece, overlooked threat, missed tactic, allowed/missed mate, quiet error); phase, piece and time-pressure analysis; established (3+ games) vs emerging (2 games) patterns; opportunity-normalised rates; confidence; evidence links; snapshots after every recompute.
- **AI coach:** provider-neutral interface; Claude implementation (official Java SDK, `claude-opus-5-5` by default, server-side refusal fallback); grounded CONTEXT block; Engine facts vs Coaching answer structure; per-game and per-move questions; stored conversations; clear "not configured" state.
- **Training:** Stockfish-verified puzzles from the player's own mistakes (unique best move, deeper re-check, forcing continuations); weakness matching; server-side validation; attempts; targeted-practice recommendations.
- **Progress:** earlier-vs-recent weakness comparison with minimum-data rules; error-rate and accuracy trends; weekly puzzle solve rate; profile evolution.
- **Frontend:** MIDNIGHT design system; dashboard, import, games, game review (board, eval bar, eval graph, move list, key moments, best-move arrows, keyboard navigation), intelligence, coach, training, progress and settings pages; Focus Mode for review and puzzles; loading, empty and error states; responsive layout.
- **Tests:** 41 backend tests (unit and Testcontainers end-to-end); frontend typecheck, lint and production build.
- **Dev tooling:** synthetic sample-game generator (Stockfish self-play, clearly labelled).

### Changed
- Scope v3.0: authentication removed from the MVP; the app opens directly on the dashboard.

### Fixed during development
- Standalone `e.p.` tokens in PGN were read as moves.
- The dashboard weakness count read a list capped at three.
- An auto-selected puzzle could be swapped away after an attempt; the selection is now pinned in the URL.
