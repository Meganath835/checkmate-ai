package com.checkmateai.engine;

/** Raised when Stockfish is not configured, fails to start, crashes or times out. */
public class EngineException extends RuntimeException {

    public EngineException(String message) {
        super(message);
    }

    public EngineException(String message, Throwable cause) {
        super(message, cause);
    }
}
