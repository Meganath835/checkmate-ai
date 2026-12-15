package com.checkmateai.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.checkmateai.common.error.ApiException;

/**
 * Slows password guessing: after {@code maxFailedLogins} wrong passwords for one email, that email
 * is locked for {@code lockoutMinutes}. Counted per email (not per IP) and kept in memory, which is
 * enough for a single server; a multi-server deployment would move this into the database.
 */
@Component
class LoginAttemptLimiter {

    private static final int PRUNE_ABOVE = 10_000;

    private record State(int failures, Instant lockedUntil) {
    }

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration lockout;
    private final Clock clock;

    @Autowired
    LoginAttemptLimiter(AuthProperties props) {
        this(props, Clock.systemUTC());
    }

    LoginAttemptLimiter(AuthProperties props, Clock clock) {
        this.maxFailures = props.maxFailedLogins();
        this.lockout = Duration.ofMinutes(props.lockoutMinutes());
        this.clock = clock;
    }

    /** Throws 429 while {@code email} is locked. */
    void checkAllowed(String email) {
        State s = states.get(email);
        if (s != null && s.lockedUntil() != null && clock.instant().isBefore(s.lockedUntil())) {
            long seconds = Duration.between(clock.instant(), s.lockedUntil()).toSeconds();
            long minutes = Math.max(1, (seconds + 59) / 60); // round up: "15 minutes", never "0 minutes"
            throw ApiException.tooManyRequests("TOO_MANY_ATTEMPTS",
                    "Too many failed logins for this account. Try again in " + minutes + " minute" + (minutes == 1 ? "" : "s") + ".");
        }
    }

    void failed(String email) {
        Instant now = clock.instant();
        states.compute(email, (k, s) -> {
            boolean fresh = s == null || (s.lockedUntil() != null && !now.isBefore(s.lockedUntil()));
            int failures = fresh ? 1 : s.failures() + 1;
            return failures >= maxFailures ? new State(0, now.plus(lockout)) : new State(failures, null);
        });
        if (states.size() > PRUNE_ABOVE) {
            states.entrySet().removeIf(e -> e.getValue().lockedUntil() == null || !now.isBefore(e.getValue().lockedUntil()));
        }
    }

    void succeeded(String email) {
        states.remove(email);
    }
}
