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

- **AI coach on Gemini:** new `GeminiCoachClient`; `COACH_PROVIDER` chooses `gemini` (default, uses the free-tier `GEMINI_API_KEY`) or `anthropic` (Claude). The coach status now reports the real provider, and the coach and settings pages name the key that provider needs. New error code `COACH_BUSY` (Gemini high demand, after one retry) plus `COACH_TIMEOUT`, `COACH_MODEL_NOT_FOUND`.

- **Local scoresheet reader (default):** `PaddleScoresheetReader` sends the photo to the local OCR service (`ocr-service/service.py`: OpenCV + PaddleOCR), 2–4 s per sheet instead of 50–70 s, free, and the photo never leaves the machine. `SCORESHEET_PROVIDER` chooses `paddle` (default) or `gemini`; `OCR_SERVICE_URL`, optional `OCR_SERVICE_TOKEN`, `OCR_TIMEOUT_SECONDS`. Clear errors when the service isn't running, when no move table is found, and for HEIC photos (not readable locally). The scan screen's wording (privacy note, wait time, accepted formats) follows the provider.
- **Safer move correction:** whole-game beam search, so later moves can overrule an early misread; an automatic correction must only swap look-alike characters (inventing or dropping a character needs the player); a move written without needed disambiguation offers both pieces.
- **Coach fallback models:** when the main Gemini model is busy (503) or over its free quota (429), `COACH_GEMINI_FALLBACK_MODELS` (default `gemini-3.5-flash-lite,gemini-2.5-flash`) are tried in turn, 45 s per attempt (`COACH_TIMEOUT_SECONDS`); the stored reply records the model that answered.

- **Scoresheet templates (Scoresheets page):** design a printable A4 scoresheet: title, 40/60/80/100 moves, 1–3 columns, any of 10 header boxes, notes box, signature lines, a logo box (the Checkmate AI crown as a placeholder, on by default); live PDF preview; save, edit, delete and download templates (per player, up to 30; migration V5 `scoresheet_template`). Layouts that would leave rows under ~5 mm are refused with advice. Each PDF carries ArUco corner markers and a QR code describing every move box (`/api/scoresheet-templates/*`, PDFBox + ZXing).
- **Exact template reading:** the OCR service recognises its own templates (markers → straightened page, QR → layout) and reads each move box directly, falling back to grid detection for any other sheet. Its response now says `layout: template|grid`. The scan screen links to the templates.

### Changed
- Upload limit raised to 10 MB for photos; PGN files keep their 5 MB limit.
- The AI coach no longer needs a paid Anthropic key.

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
