# Checkmate AI — Product Requirements (MVP)

| Field | Value |
|---|---|
| Version | 3.0 (MVP, authentication removed) |
| Status | Implemented — see PROJECT_STATUS.md |
| Last updated | 6 December 2026 |

## 1. Product

Checkmate AI is a chess improvement platform. It analyses a player's games with Stockfish, identifies weaknesses that recur across games, explains them through an AI coach grounded in engine data, trains them with puzzles built from the player's own positions, and measures whether they become less frequent.

**Philosophy:** don't just say what went wrong. Show why it keeps happening, how to fix it, and whether it is improving.

**Core workflow:** Upload PGN → Analyse games → Understand behaviour → Personalised coaching → Practise → Track improvement.

## 2. Scope change (v3.0): no authentication

Authentication is deferred. The MVP has:

- **No** registration, login, logout, JWT, Spring Security, password hashing, account management or protected routes.
- The app opens directly on the **Player Dashboard**.
- A single **local player profile** (seeded by database migration) owns every record: games, analysis, intelligence data, puzzle attempts, coach conversations, progress snapshots.
- Every owned table carries `player_id`, and services take an explicit `playerId`. Only controllers resolve the current player, through `CurrentPlayerProvider`. Adding authentication later means replacing that one implementation; the analysis, intelligence, coach and training modules don't change.
- Because there is no authentication, the backend binds to `127.0.0.1` only.

## 3. In scope (MVP modules)

| # | Module | Delivered capability |
|---|---|---|
| 1 | Local player profile | Display name, rating and rating type, chess usernames (used to detect your side in PGNs), basic settings |
| 2 | PGN import & games | Multi-game PGN upload (≤5 MB, ≤500 games); move-by-move legality validation; metadata (players, ratings, date, result, opening from headers or inferred from the Lichess openings dataset, time control, termination, `[%clk]` clocks); duplicate prevention; games list, filters, search; per-game viewer; assign side; delete |
| 3 | Stockfish analysis | Background job queue; every position analysed (MultiPV 2); win-probability-based classification with documented thresholds; critical positions; best moves and lines; accuracy; evaluation graph; interactive board with move navigation and highlights |
| 4 | Player Intelligence Engine | Rule-based tagging of mistakes (hung piece, overlooked threat, missed tactic, allowed/missed mate, quiet error); piece-by-piece and phase breakdowns; time-pressure correlation (only with reliable clocks); recurring-pattern detection with frequency, opportunity-normalised rates, confidence, first/last occurrence and evidence links |
| 5 | AI Coach | Chat per game or general; explain a specific move; answers grounded in a structured context of engine facts and detected patterns; separate "Engine facts" and "Coaching" sections; refuses to invent evaluations; clear "not configured" state |
| 6 | Personalised training | Puzzles only from Stockfish-verified positions with a single clearly best move; linked to weaknesses; server-side solution validation; attempts recorded; targeted practice per weakness |
| 7 | Progress tracking | Earlier-versus-recent comparisons per weakness (rates per opportunity, minimum data, no claim without evidence); error-rate and accuracy trends; puzzle performance by week; profile evolution snapshots after each new game |
| 8 | Focus Mode & settings | Distraction-free game review and puzzle solving; explanation level, answer length, engine depth, auto-analyse, board coordinates |

### Pages

Dashboard (`/`), Import, Games, Game analysis, Player intelligence, AI coach, Training, Progress, Settings, plus Focus Mode routes. There are no landing, register or login pages.

## 4. Key product rules

1. **No fake functionality.** Every number shown comes from stored analysis, features or attempts. Without Stockfish, games import but aren't analysed. Without an API key, the coach says it isn't configured.
2. **Stockfish is the only source of evaluations.** The LLM explains; it never evaluates.
3. **No weakness from a single mistake.** A pattern needs 3 or more distinct games to be reported as recurring. Two games make an "emerging signal" that is labelled as such. One game makes nothing.
4. **Fair progress comparisons.** Rates are per 100 opportunities, and each half needs 3 or more games and 20 or more opportunities. Otherwise the trend is "not enough data".
5. **Puzzles are earned.** A position becomes a puzzle only when the best move beats the second-best by at least 15 win-percentage points, keeps a reasonable position, and is confirmed again at a deeper search.

## 5. Excluded from MVP

Online multiplayer; a custom engine; opening-locked sparring bots; scoresheet OCR; repertoire management; rating-band opening filters; multi-theme puzzle combiner; endgame conversion trainer; sharpness / only-move meter; social features; payments; gamification; Chess.com/Lichess API import; daily training plans; lesson and opening recommendations; weekly AI summaries; streaks. *(The last five were in PRD v2 and moved to V1.1.)*

## 6. MVP completion criteria (auth items replaced)

1. App opens on the dashboard with the local profile.
2. Upload a valid PGN.
3. Import one or many games.
4. View imported games.
5. Run Stockfish analysis.
6. Review games on an interactive board.
7. See move classifications and evaluations.
8. See recurring weaknesses supported by multiple games.
9. Ask the AI coach questions grounded in the game data.
10. Receive puzzles from validated positions.
11. Attempt puzzles with results recorded.
12. View progress over time.
13. Import more games and see the profile update.
