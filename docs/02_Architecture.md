# System Architecture

## Overview

```
Browser ──► Next.js (port 3100) ──/api/* rewrite──► Spring Boot (127.0.0.1:8085) ──► PostgreSQL (5433)
                                                         │
                                                         ├──► Stockfish process(es) over UCI
                                                         └──► Anthropic API (server-side key)
```

The browser never talks to the backend directly. Secrets (LLM key, database credentials) exist only in the backend environment.

## Backend modules (`com.checkmateai.*`)

| Package | Responsibility | Depends on |
|---|---|---|
| `common` | Error envelope (`ApiException`, `GlobalExceptionHandler`), `CurrentPlayerProvider`, domain events, CORS | — |
| `profile` | Local player profile, chess usernames, settings | common |
| `chess` | SAN↔UCI, legal-move matching, board inspection (en prise, material), game phase | chesslib |
| `game` | PGN parsing (`pgn`), opening inference (`opening`), import + dedup, game queries | profile, chess |
| `engine` | `ChessEngine` interface; `StockfishEngine` pool of `UciProcess`es with timeouts | — |
| `analysis` | Job queue + runner, `GameAnalyzer`, classification, persistence, analysis queries | game, engine |
| `intelligence` | `MoveFeatureExtractor` (rules), `PatternDetector`, `PatternRates`, profile queries | analysis, game |
| `training` | `PuzzleGenerator` (verification), deck, validation, attempts, practice advice | analysis, intelligence, engine |
| `coach` | `CoachModelClient` (provider-neutral) + `AnthropicCoachClient`, `CoachContextBuilder`, prompts, conversations | intelligence, analysis, game |
| `progress` | Earlier-vs-recent trends, game buckets, puzzle progress, dashboard aggregation | intelligence, training |
| `pipeline` | Orchestrates analysis → features → puzzles → profile recompute | intelligence, training |

Controllers only translate HTTP to service calls. They resolve the player through `CurrentPlayerProvider`; services always take an explicit `playerId`. Repositories filter by `player_id` or verify ownership before returning data.

The Player Intelligence Engine depends only on stored engine results. It has no dependency on the coach or the UI. The coach and training modules consume its read API.

## Processing flow

1. **Import** (`GameImportService`): PGN is parsed and every move validated by replaying it with chesslib. The service then extracts metadata, infers the opening, resolves the player's side from saved usernames, computes a dedup hash (players, date, result, start position, moves) and stores the game and its moves. After commit it publishes `GamesImported`.
2. **Queue** (`AnalysisJobService`): if auto-analyse is on, one `analysis_job` per game is created and submitted after commit. Jobs survive restarts: RUNNING jobs are re-queued on startup.
3. **Analyse** (`AnalysisJobRunner` → `GameAnalyzer`): every position is searched to the configured depth with MultiPV 2. Checkmate and stalemate are scored by rules. Long engine work runs outside database transactions, and progress is written in short transactions. Any engine failure marks the job FAILED and stores nothing.
4. **Persist** (`AnalysisPersistence.store`): replaces any previous analysis of the game atomically.
5. **Profile update** (`ProfileUpdatePipeline`, synchronous on the job thread and serialised by a lock):
   `IntelligenceService.processGame` (features) → `PuzzleGenerator.generateForGame` (verified puzzles) → `IntelligenceService.recompute` (patterns, evidence, snapshot). The job is marked DONE afterwards, so a finished job means an updated profile.
6. Side changes and deletions publish `GameChanged`; the pipeline rebuilds on a background thread.

## Move classification

Scores are converted to the mover's win probability:
`win% = 50 + 50 · (2 / (1 + e^(−0.00368208·cp)) − 1)`. A mate counts as 100% or 0%.

`loss = win%(best move) − win%(move played)`, where the "best move" figure is the evaluation of the position before the move and the "played" figure is the evaluation after it. Loss is 0 when the engine's best move was played.

| Classification | Rule (configurable in `application.yml`) |
|---|---|
| Best | engine best move played, or loss < 0.5 |
| Good | loss < 5 |
| Inaccuracy | loss ≥ 5 |
| Mistake | loss ≥ 10 |
| Blunder | loss ≥ 15 |

Per-move accuracy is `103.1668·e^(−0.04354·loss) − 3.1669`, clamped to 0–100. Game accuracy is the mean of per-move accuracies. A position is **critical** if the best move beats the second-best by at least 20 points, or the move was a mistake or blunder.

## Player Intelligence Engine

**Feature extraction** (`MoveFeatureExtractor`) runs on every player move. Phase, piece moved and threat faced are always recorded. Tags are recorded only for mistakes and blunders:

| Tag | Rule |
|---|---|
| HUNG_PIECE | Stockfish's best reply captures a non-pawn piece that is en prise after the move, and that piece was not already en prise before it |
| OVERLOOKED_THREAT | Same capture, but the piece was already en prise before the move |
| MISSED_TACTIC | Stockfish's best move was a capture, check or promotion and something else was played |
| ALLOWED_MATE | After the move, Stockfish shows a forced mate for the opponent that wasn't there before |
| MISSED_MATE | A forced mate existed and the move lost it |
| QUIET_ERROR | A mistake or blunder with none of the tactical causes above |

"En prise" means the piece is attacked and either undefended or attacked by a cheaper piece. Pins and longer exchanges are not considered; this is a documented heuristic.

**Phase** is endgame when non-pawn material ≤ 20, or ≤ 26 with no queens on the board. Opening is the first 12 moves when not an endgame. Everything else is middlegame.

**Time pressure** applies only when the game has (nearly) complete clock data. A move counts as under pressure when the clock is below 10% of the base time, clamped to 10–60 s (30 s if the time control is unknown).

**Pattern detection** (`PatternDetector`, pure):

- Tag patterns (`TAG`, plus `TAG:PIECE` for hung and overlooked pieces). Rate is per 100 moves; for overlooked threats it's per 100 positions where such a piece was under attack.
- Phase, piece and time-pressure patterns are reported only when the rate is at least 1.5× (2× for time pressure) the player's own baseline, with enough moves.
- **3 or more distinct games = ESTABLISHED**, 2 = EMERGING, 1 = nothing.
- Confidence: HIGH with 6+ supporting games out of 10+ analysed; MEDIUM with 4+ out of 6+; otherwise LOW.
- Each pattern stores occurrences, distinct games, opportunities, rate, baseline, confidence, status, first and last occurrence, and evidence (move feature → game, ply).
- Each recompute writes a `weakness_snapshot` per pattern; this history drives the "profile evolution" view.

## Training

Candidates are the player's mistakes and blunders where the stored MultiPV shows best − second ≥ 15 win-percentage points and best ≥ 30%. Each candidate is re-searched at `defaultDepth + 4`. The deeper search must agree on the best move and the gap.

The solution extends through further player moves (up to 3) only while each is also unique and forcing. It always ends on a player move. Puzzles are matched to weaknesses by tag, piece, phase or piece-moved.

Validation happens on the server: the client submits the line so far; an alternative move that delivers checkmate is also accepted. An attempt is recorded only on a final outcome (solved, wrong, or solution revealed).

## AI coach

`CoachContextBuilder` assembles a CONTEXT block containing:

- profile statistics;
- ESTABLISHED weaknesses and EMERGING signals, kept as separate lists;
- phase, piece and time-pressure breakdowns;
- for a selected game: metadata, accuracy, thresholds, and up to 14 key moments (move, classification, evaluation before and after, Stockfish best move and line, detected causes);
- the focus move with its FEN.

The system prompt (`CoachPrompts`) forbids inventing evaluations, lines or weaknesses. It requires two sections, **Engine facts** and **Coaching**. It treats PGN text as data rather than instructions, and adapts to the explanation level and answer length from settings.

Provider: chosen by `COACH_PROVIDER` in `CoachModelConfig`.
- `gemini` (default): `GeminiCoachClient` calls the Gemini generateContent REST API with `GEMINI_API_KEY` (the same free-tier key as scoresheet scanning; sent in a header, never in the URL). Model from `COACH_GEMINI_MODEL` (default `gemini-3.5-flash`), 120 s timeout (`COACH_TIMEOUT_SECONDS`), one quiet retry when Gemini answers "busy" (503), then `COACH_BUSY`. A reply cut off at the token limit is kept with a note.
- `anthropic`: `AnthropicCoachClient` (official Java SDK) with `ANTHROPIC_API_KEY`; model from `COACH_MODEL` (default `claude-opus-5-5`) at medium effort, with server-side refusal fallback enabled.

Each failure type maps to a clear API error. Messages are stored only after a successful reply. To add a provider, implement `CoachModelClient` and select it in `CoachModelConfig`.

## Frontend

- `src/app/(app)/*` contains the pages inside the app shell; `src/app/focus/*` contains the shell-less Focus Mode.
- `src/lib/api.ts` is a typed fetch client with the error envelope. `src/lib/queries.ts` holds the TanStack Query hooks and the invalidation rules: finished analysis jobs refresh all derived data.
- `src/components/ui` holds shadcn-style primitives; `components/shared` holds badges, states and page scaffolding; `components/chess` holds the board, eval bar and graph, game reviewer and puzzle solver; `components/charts` holds single-series SVG charts.
- MIDNIGHT design tokens live in `globals.css` (`@theme`). The fonts are Geist for UI text and JetBrains Mono for notation and numbers.

## Deliberate non-choices

There's no Redis, Kafka, microservices or Kubernetes. One user plus an in-process job queue persisted in PostgreSQL covers the MVP. There's no machine learning: all detection is rule-based and explainable.
