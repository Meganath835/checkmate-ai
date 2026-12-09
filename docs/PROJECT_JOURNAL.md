# Project Journal

## Session 1 — 2026-12-05/06: MVP build

**Objective:** build the Checkmate AI MVP from scratch in a new folder, following the master prompt and the no-authentication scope change.

**Decisions**
- Fresh repository; the earlier prototype was not reused, as instructed.
- Spring Boot 4.1.3 (latest stable line; 4.2.0 had just been released) compiled for Java 21 (the machine has JDK 23).
- chesslib (Apache-2.0, from JitPack) for rules. SAN matching against legal moves is our own code, for lenient-but-exact PGN parsing.
- Stockfish 19 as an external UCI process. An in-process job queue persisted in PostgreSQL; no Redis or Kafka.
- Win-probability classification (Lichess-style) rather than raw centipawns, because swings in already-decided positions shouldn't count as blunders.
- Pattern detection is rule-based and transparent. Weaknesses need 3+ distinct games; rates are normalised per opportunity.
- Puzzles need a unique best move (15-point gap), confirmed at a deeper search. This makes puzzles rarer but trustworthy.
- AI provider: Claude through the official Java SDK, behind a provider-neutral interface.
- Ports: backend 8085 and frontend 3100, because 8080 and 3000 were already used by other apps on this machine.

**Challenges**
- Hibernate schema validation needs `double precision`, not `numeric`, for `Double` fields; fixed before the first migration ran.
- After-commit event listeners can't write inside the finished transaction, so profile rebuilds after side changes run on a background thread, serialised with a lock.
- Synthetic sample games (a weak engine vs a stronger engine) produce few unique-answer positions: 2 puzzles from 8 games. Real human games are expected to yield more, because simple tactical oversights have a single clear refutation.

**Outcome:** all MVP modules implemented and verified end to end with real Stockfish and PostgreSQL (see PROJECT_STATUS.md).

**Next:** product-owner review; try with real exported games; configure `ANTHROPIC_API_KEY` to exercise the live coach.
