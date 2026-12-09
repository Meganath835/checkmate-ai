package com.checkmateai.analysis;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.checkmateai.common.events.DomainEvents;
import com.checkmateai.engine.EngineException;
import com.checkmateai.engine.EngineProperties;
import com.checkmateai.engine.ChessEngine;

import jakarta.annotation.PreDestroy;

/**
 * Executes analysis jobs on a small in-process thread pool sized to the
 * Stockfish pool. No external queue is needed for a single-user MVP; jobs are
 * persisted, so queued or interrupted work resumes after a restart.
 */
@Component
public class AnalysisJobRunner {

    private static final Logger log = LoggerFactory.getLogger(AnalysisJobRunner.class);

    private final AnalysisPersistence persistence;
    private final GameAnalyzer analyzer;
    private final ChessEngine engine;
    private final ApplicationEventPublisher events;
    private final ExecutorService executor;

    public AnalysisJobRunner(AnalysisPersistence persistence, GameAnalyzer analyzer, ChessEngine engine,
                             ApplicationEventPublisher events, EngineProperties engineProps) {
        this.persistence = persistence;
        this.analyzer = analyzer;
        this.engine = engine;
        this.events = events;
        AtomicInteger counter = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(engineProps.poolSize(), r -> {
            Thread t = new Thread(r, "analysis-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public void submit(long jobId) {
        executor.submit(() -> run(jobId));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumeOnStartup() {
        List<Long> ids = persistence.requeueInterruptedAndListQueued();
        if (!ids.isEmpty()) {
            log.info("Resuming {} queued analysis job(s)", ids.size());
        }
        ids.forEach(this::submit);
    }

    void run(long jobId) {
        AnalysisPersistence.JobInput input;
        try {
            input = persistence.start(jobId);
        } catch (RuntimeException e) {
            log.error("Could not start analysis job {}", jobId, e);
            return;
        }
        if (input == null) {
            return; // job no longer queued
        }
        GameAnalyzer.GameResult result;
        try {
            engine.newGame();
            int[] lastSaved = {0};
            result = analyzer.analyse(input.moves(), input.depth(), done -> {
                if (done - lastSaved[0] >= 5 || done == input.moves().size() + 1) {
                    persistence.progress(jobId, done);
                    lastSaved[0] = done;
                }
            });
        } catch (EngineException e) {
            log.warn("Analysis job {} failed: {}", jobId, e.getMessage());
            persistence.fail(jobId, "Stockfish error: " + e.getMessage());
            return;
        } catch (RuntimeException e) {
            log.error("Analysis job {} failed unexpectedly", jobId, e);
            persistence.fail(jobId, "Unexpected error during analysis: " + e.getMessage());
            return;
        }

        try {
            persistence.store(input.gameId(), engine.name(), input.depth(), result);
        } catch (RuntimeException e) {
            log.error("Storing analysis for job {} failed", jobId, e);
            persistence.fail(jobId, "Could not store analysis results");
            return;
        }

        // Downstream modules (intelligence, training) react synchronously so the job
        // is only marked DONE once the player profile reflects this game.
        String warning = null;
        try {
            events.publishEvent(new DomainEvents.GameAnalyzed(input.playerId(), input.gameId(), jobId));
        } catch (RuntimeException e) {
            log.error("Post-analysis processing failed for game {}", input.gameId(), e);
            warning = "Analysis stored, but profile update failed: " + e.getMessage();
        }
        persistence.succeed(jobId, warning);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
