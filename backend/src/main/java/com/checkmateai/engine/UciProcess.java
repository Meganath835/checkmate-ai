package com.checkmateai.engine;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One Stockfish process driven over the UCI protocol. Output is read on a
 * background thread so searches can be bounded by a timeout.
 * Not thread-safe; {@link StockfishEngine} hands each instance to one caller at a time.
 */
final class UciProcess implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(UciProcess.class);
    private static final String EOF = "\u0000EOF";

    private final Process process;
    private final BufferedWriter input;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private final String name;
    private int currentMultiPv = -1;

    UciProcess(String path, int threads, int hashMb) {
        try {
            process = new ProcessBuilder(path).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new EngineException("Could not start Stockfish at '" + path + "': " + e.getMessage(), e);
        }
        input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        Thread reader = new Thread(this::pump, "stockfish-reader");
        reader.setDaemon(true);
        reader.start();

        send("uci");
        String id = null;
        String line;
        while (!(line = next(10_000)).equals("uciok")) {
            if (line.startsWith("id name ")) {
                id = line.substring(8).trim();
            }
        }
        name = id == null ? "Stockfish" : id;
        send("setoption name Threads value " + threads);
        send("setoption name Hash value " + hashMb);
        ready();
    }

    String name() {
        return name;
    }

    boolean isAlive() {
        return process.isAlive();
    }

    void newGame() {
        send("ucinewgame");
        ready();
    }

    EngineResult analyse(String fen, int depth, int multiPv, long timeoutMs) {
        if (multiPv != currentMultiPv) {
            send("setoption name MultiPV value " + multiPv);
            ready();
            currentMultiPv = multiPv;
        }
        send("position fen " + fen);
        send("go depth " + depth);

        TreeMap<Integer, EngineResult.Line> best = new TreeMap<>();
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean stopSent = false;
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                if (stopSent) {
                    throw new EngineException("Stockfish did not respond to stop within the timeout");
                }
                log.warn("Search timed out after {} ms at depth target {}; stopping", timeoutMs, depth);
                send("stop");
                stopSent = true;
                deadline = System.currentTimeMillis() + 5_000;
                continue;
            }
            String line = poll(remaining);
            if (line == null) {
                continue; // deadline reached: the loop sends "stop" and keeps the deepest result so far
            }
            if (line.startsWith("bestmove")) {
                String[] parts = line.split("\\s+");
                String bm = parts.length > 1 && !parts[1].equals("(none)") ? parts[1] : null;
                List<EngineResult.Line> ordered = new ArrayList<>(best.values());
                if (bm == null) {
                    ordered.clear();
                }
                return new EngineResult(List.copyOf(ordered), bm);
            }
            EngineResult.Line parsed = parseInfo(line);
            if (parsed != null) {
                best.put(parsed.multiPv(), parsed);
            }
        }
    }

    /** Parses an "info" line carrying a score and pv; bound (lowerbound/upperbound) lines are ignored. */
    static EngineResult.Line parseInfo(String line) {
        if (!line.startsWith("info ") || !line.contains(" score ") || !line.contains(" pv ")
                || line.contains("lowerbound") || line.contains("upperbound")) {
            return null;
        }
        String[] t = line.split("\\s+");
        int multiPv = 1;
        int depth = 0;
        Integer cp = null;
        Integer mate = null;
        List<String> pv = List.of();
        for (int i = 1; i < t.length; i++) {
            switch (t[i]) {
                case "depth" -> depth = Integer.parseInt(t[++i]);
                case "multipv" -> multiPv = Integer.parseInt(t[++i]);
                case "score" -> {
                    String kind = t[++i];
                    int value = Integer.parseInt(t[++i]);
                    if (kind.equals("cp")) {
                        cp = value;
                    } else if (kind.equals("mate")) {
                        mate = value;
                    }
                }
                case "pv" -> {
                    pv = List.copyOf(Arrays.asList(t).subList(i + 1, t.length));
                    i = t.length;
                }
                default -> { }
            }
        }
        if (cp == null && mate == null) {
            return null;
        }
        return new EngineResult.Line(multiPv, depth, cp, mate, pv);
    }

    private void ready() {
        send("isready");
        String line;
        while (!(line = next(15_000)).equals("readyok")) {
            log.trace("engine: {}", line);
        }
    }

    private void send(String command) {
        try {
            input.write(command);
            input.write('\n');
            input.flush();
        } catch (IOException e) {
            throw new EngineException("Lost connection to Stockfish: " + e.getMessage(), e);
        }
    }

    private String next(long timeoutMs) {
        try {
            String line = lines.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (line == null) {
                throw new EngineException("Timed out waiting for Stockfish output");
            }
            if (line == EOF) {
                throw new EngineException("Stockfish process exited unexpectedly");
            }
            return line;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EngineException("Interrupted while waiting for Stockfish", e);
        }
    }

    /** Like {@link #next(long)} but returns null on timeout instead of throwing. */
    private String poll(long timeoutMs) {
        try {
            String line = lines.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (line == EOF) {
                throw new EngineException("Stockfish process exited unexpectedly");
            }
            return line;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EngineException("Interrupted while waiting for Stockfish", e);
        }
    }

    private void pump() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line.trim());
            }
        } catch (IOException ignored) {
            // process closed
        } finally {
            lines.add(EOF);
        }
    }

    @Override
    public void close() {
        try {
            send("quit");
        } catch (EngineException ignored) {
            // already gone
        }
        try {
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }
}
