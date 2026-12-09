package com.checkmateai.pipeline;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.checkmateai.common.events.DomainEvents;
import com.checkmateai.intelligence.IntelligenceService;
import com.checkmateai.training.PuzzleGenerator;

/**
 * Orchestrates the post-analysis flow:
 * Stockfish results -> move features -> puzzles -> recomputed player profile (+ snapshot).
 * Lives outside the analysis, intelligence and training modules so none of
 * them depends on the others' write paths.
 */
@Component
public class ProfileUpdatePipeline {

    private static final Logger log = LoggerFactory.getLogger(ProfileUpdatePipeline.class);

    private final IntelligenceService intelligence;
    private final PuzzleGenerator puzzles;
    /** Serialises profile recomputation; held outside DB transactions so each step commits before the next. */
    private final Object lock = new Object();
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "profile-rebuild");
        t.setDaemon(true);
        return t;
    });

    public ProfileUpdatePipeline(IntelligenceService intelligence, PuzzleGenerator puzzles) {
        this.intelligence = intelligence;
        this.puzzles = puzzles;
    }

    /** Runs synchronously on the analysis worker thread, after the analysis is committed. */
    @EventListener
    public void onGameAnalyzed(DomainEvents.GameAnalyzed event) {
        synchronized (lock) {
            processAnalyzed(event);
        }
    }

    private void processAnalyzed(DomainEvents.GameAnalyzed event) {
        int moves = intelligence.processGame(event.playerId(), event.gameId());
        int created = 0;
        if (moves > 0) {
            try {
                created = puzzles.generateForGame(event.playerId(), event.gameId());
            } catch (RuntimeException e) {
                // Puzzles are optional output; the profile update must still happen.
                log.warn("Puzzle generation failed for game {}: {}", event.gameId(), e.getMessage());
            }
        }
        intelligence.recompute(event.playerId());
        log.info("Game {} processed: {} player moves, {} new puzzles", event.gameId(), moves, created);
    }

    /**
     * Side changed or game deleted: rebuild what depends on it. Runs on a
     * background thread (puzzle verification uses Stockfish, and after-commit
     * listeners must not write inside the finished transaction).
     */
    @TransactionalEventListener
    public void onGameChanged(DomainEvents.GameChanged event) {
        background.submit(() -> {
            try {
                synchronized (lock) {
                    rebuild(event);
                }
            } catch (RuntimeException e) {
                log.error("Profile rebuild failed after change to game {}", event.gameId(), e);
            }
        });
    }

    @PreDestroy
    void shutdown() {
        background.shutdownNow();
    }

    private void rebuild(DomainEvents.GameChanged event) {
        if (!event.deleted()) {
            puzzles.removeForGame(event.gameId());
            int moves = intelligence.processGame(event.playerId(), event.gameId());
            if (moves > 0) {
                try {
                    puzzles.generateForGame(event.playerId(), event.gameId());
                } catch (RuntimeException e) {
                    log.warn("Puzzle generation failed for game {}: {}", event.gameId(), e.getMessage());
                }
            }
        }
        intelligence.recompute(event.playerId());
    }
}
