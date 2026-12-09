package com.checkmateai.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * Pool of Stockfish processes. Each analysis call borrows one process; a
 * process that fails is discarded and replaced lazily. No result is ever
 * produced without a successful engine search.
 */
@Component
public class StockfishEngine implements ChessEngine {

    private static final Logger log = LoggerFactory.getLogger(StockfishEngine.class);

    private final EngineProperties props;
    private final LinkedBlockingQueue<UciProcess> idle = new LinkedBlockingQueue<>();
    private final AtomicInteger created = new AtomicInteger();
    private volatile String engineName;

    public StockfishEngine(EngineProperties props) {
        this.props = props;
    }

    @Override
    public EngineResult analyse(String fen, int depth, int multiPv) {
        UciProcess engine = borrow();
        boolean healthy = false;
        try {
            EngineResult result = engine.analyse(fen, depth, multiPv, props.positionTimeoutMs());
            healthy = true;
            return result;
        } finally {
            if (healthy && engine.isAlive()) {
                idle.offer(engine);
            } else {
                discard(engine);
            }
        }
    }

    /** Resets the engine's hash between games, so results do not depend on analysis order. */
    @Override
    public void newGame() {
        UciProcess engine = borrow();
        try {
            engine.newGame();
            idle.offer(engine);
        } catch (EngineException e) {
            discard(engine);
            throw e;
        }
    }

    @Override
    public String name() {
        if (engineName == null) {
            UciProcess p = borrow();
            idle.offer(p);
        }
        return engineName;
    }

    @Override
    public EngineStatus status() {
        String problem = configurationProblem();
        if (problem != null) {
            return new EngineStatus(false, null, problem);
        }
        try {
            return new EngineStatus(true, name(), "Ready");
        } catch (EngineException e) {
            return new EngineStatus(false, null, e.getMessage());
        }
    }

    private String configurationProblem() {
        if (props.path() == null || props.path().isBlank()) {
            return "Stockfish is not configured. Set STOCKFISH_PATH to the Stockfish executable.";
        }
        Path p = Path.of(props.path());
        if (!Files.isRegularFile(p)) {
            return "Stockfish executable not found at " + props.path();
        }
        return null;
    }

    private UciProcess borrow() {
        String problem = configurationProblem();
        if (problem != null) {
            throw new EngineException(problem);
        }
        UciProcess engine = idle.poll();
        if (engine != null) {
            return engine;
        }
        if (created.incrementAndGet() <= props.poolSize()) {
            try {
                UciProcess p = new UciProcess(props.path(), props.threads(), props.hashMb());
                engineName = p.name();
                log.info("Started {} (pool {}/{})", p.name(), created.get(), props.poolSize());
                return p;
            } catch (EngineException e) {
                created.decrementAndGet();
                throw e;
            }
        }
        created.decrementAndGet();
        try {
            UciProcess p = idle.poll(10, TimeUnit.MINUTES);
            if (p == null) {
                throw new EngineException("No Stockfish process became available");
            }
            return p;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EngineException("Interrupted while waiting for Stockfish", e);
        }
    }

    private void discard(UciProcess engine) {
        created.decrementAndGet();
        engine.close();
    }

    @PreDestroy
    void shutdown() {
        UciProcess p;
        while ((p = idle.poll()) != null) {
            p.close();
        }
    }
}
