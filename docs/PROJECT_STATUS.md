# Project Status

| Field | Value |
|---|---|
| Version | 0.1.0 (MVP) |
| Phase | MVP implemented; awaiting product-owner review |
| Last updated | 6 December 2026 |

## Phases

| # | Phase | Status |
|---|---|---|
| 1 | Repository and architecture | ✅ Done |
| 2 | Backend and database foundation | ✅ Done |
| 3 | Local profile (authentication removed by scope change) | ✅ Done |
| 4 | Frontend foundation and dashboard | ✅ Done |
| 5 | PGN import and game management | ✅ Done |
| 6 | Stockfish integration and analysis | ✅ Done |
| 7 | Player Intelligence Engine | ✅ Done |
| 8 | AI coach | ✅ Implemented; live LLM call **not yet exercised** (no API key on this machine) |
| 9 | Personalised training | ✅ Done |
| 10 | Progress tracking and Focus Mode | ✅ Done |
| 11 | Integration testing, security review, docs | ✅ Done (see notes) |

## Completion criteria (verified 2026-12-06 with Stockfish 19 + PostgreSQL)

| # | Criterion | Result |
|---|---|---|
| 1 | Opens on dashboard with local profile | ✅ |
| 2–4 | Upload PGN, import many games, view games | ✅ 14 synthetic games; duplicates and invalid files rejected |
| 5 | Run Stockfish analysis | ✅ Automatic queue (about 20–40 s per game at depth 16) |
| 6–7 | Interactive board, classifications, evaluations | ✅ |
| 8 | Recurring weaknesses supported by multiple games | ✅ 4 established (3+ games), 3 emerging |
| 9 | Coach grounded in game data | ✅ Verified by integration test with a stub model (prompt contains the engine facts); ⚠️ live Claude call untested until `ANTHROPIC_API_KEY` is set |
| 10–11 | Validated puzzles, attempts recorded | ✅ 5 puzzles; wrong and correct attempts recorded |
| 12 | Progress over time | ✅ |
| 13 | Import more games → profile updates | ✅ Confidence rose medium → high; new patterns; more puzzles |

## Tests

- Backend: **41 passing** (`mvn test`): PGN parsing and replay, SAN, metadata, classification, UCI parsing, feature-tag rules, pattern detection rules, progress trend rules, puzzle matching, plus a full-stack Testcontainers test.
- Frontend: typecheck, ESLint and production build pass.
- Not automated: frontend component and E2E browser tests, and visual review of the UI.

## Security review (MVP, no authentication)

- The API binds to `127.0.0.1`; the LLM key stays on the server; CORS only allows the local frontend.
- Uploads are validated: extension, 5 MB limit, NUL-byte check, 500-game cap, every move legality-checked. File names are sanitised and only a re-serialised PGN is stored.
- All queries are parameterised; every lookup is scoped by `player_id`.
- Input validation on all DTOs; puzzle moves must match a UCI regex; coach messages are capped at 4000 characters.
- Errors never expose stack traces.
- The coach prompt treats PGN text as data (prompt-injection guard). Text answers are rendered as Markdown without raw HTML.
- **Known limitation:** anyone with local access to the machine can use the API (by design until authentication is added).

## Known issues and limitations

- Few puzzles from synthetic games (5 from 14). The uniqueness rule is deliberately strict; real games are expected to yield more. Tunable via `checkmate.training.uniqueness-gap`.
- Tactical tags use a simple en-prise test (no pins or deeper exchanges); documented in the architecture doc.
- Analysis is sequential (pool size 1). Large imports take time; `ENGINE_POOL_SIZE` can be raised.
- The live AI coach has not been tested against the real API yet.

## Decisions for the product owner

1. Provide an `ANTHROPIC_API_KEY` (or choose another provider) so the live coach can be verified.
2. Confirm the thresholds: classification 5/10/15, weakness needs 3 games, puzzle gap 15.
3. Push to GitHub? A local repository is initialised; nothing has been committed or pushed.
