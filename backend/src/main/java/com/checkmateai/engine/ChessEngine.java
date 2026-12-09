package com.checkmateai.engine;

/**
 * Engine abstraction used by analysis and puzzle validation. The only
 * production implementation talks to Stockfish; tests can substitute a stub.
 */
public interface ChessEngine {

    /** Analyses {@code fen} to a fixed depth. Throws {@link EngineException} on any failure. */
    EngineResult analyse(String fen, int depth, int multiPv);

    /** Engine identification, e.g. "Stockfish 19". */
    String name();

    EngineStatus status();

    /** Clears engine state between games so results don't depend on analysis order. */
    default void newGame() {
    }

    record EngineStatus(boolean available, String name, String message) {
    }
}
