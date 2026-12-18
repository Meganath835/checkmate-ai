package com.checkmateai.scoresheet;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.checkmateai.common.error.ApiException;

/**
 * Caps scans per player per hour, since every scan is a paid call to the AI
 * provider. In memory: resets on restart, which is fine for a cost guard.
 */
@Component
public class ScanLimiter {

    private static final Duration WINDOW = Duration.ofHours(1);

    private final ScoresheetProperties props;
    private final Clock clock;
    private final Map<Long, Deque<Instant>> recent = new ConcurrentHashMap<>();

    @Autowired
    public ScanLimiter(ScoresheetProperties props) {
        this(props, Clock.systemUTC());
    }

    ScanLimiter(ScoresheetProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    /** Records a scan for the player, or throws 429 if the hourly limit is reached. */
    public void acquire(long playerId) {
        Instant now = clock.instant();
        Deque<Instant> times = recent.computeIfAbsent(playerId, id -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().isAfter(now.minus(WINDOW))) {
                times.pollFirst();
            }
            if (times.size() >= props.maxScansPerHour()) {
                long minutes = Math.max(1, (Duration.between(now, times.peekFirst().plus(WINDOW)).toSeconds() + 59) / 60);
                throw ApiException.tooManyRequests("SCAN_LIMIT_REACHED",
                        "You have reached the limit of " + props.maxScansPerHour()
                                + " scans per hour. Try again in " + minutes + " minute" + (minutes == 1 ? "" : "s") + ".");
            }
            times.addLast(now);
        }
    }
}
