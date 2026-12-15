package com.checkmateai.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;

class LoginAttemptLimiterTest {

    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-14T10:00:00Z");

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    final TestClock clock = new TestClock();
    final LoginAttemptLimiter limiter = new LoginAttemptLimiter(new AuthProperties(true, 3, 15), clock);

    @Test
    void locksAfterTheLimitAndUnlocksAfterTheWait() {
        limiter.failed("a@x.com");
        limiter.failed("a@x.com");
        assertThatCode(() -> limiter.checkAllowed("a@x.com")).doesNotThrowAnyException();
        limiter.failed("a@x.com");
        assertThatThrownBy(() -> limiter.checkAllowed("a@x.com"))
                .isInstanceOf(ApiException.class).hasMessageContaining("15 minutes");

        clock.now = clock.now.plus(Duration.ofMinutes(15));
        assertThatCode(() -> limiter.checkAllowed("a@x.com")).doesNotThrowAnyException();
        limiter.failed("a@x.com"); // counting starts again after a lock expires
        assertThatCode(() -> limiter.checkAllowed("a@x.com")).doesNotThrowAnyException();
    }

    @Test
    void aSuccessfulLoginClearsTheCountAndEmailsAreCountedSeparately() {
        limiter.failed("a@x.com");
        limiter.failed("a@x.com");
        limiter.succeeded("a@x.com");
        limiter.failed("a@x.com");
        limiter.failed("a@x.com");
        assertThatCode(() -> limiter.checkAllowed("a@x.com")).doesNotThrowAnyException();

        limiter.failed("b@x.com");
        limiter.failed("b@x.com");
        limiter.failed("b@x.com");
        assertThatThrownBy(() -> limiter.checkAllowed("b@x.com")).isInstanceOf(ApiException.class);
        assertThatCode(() -> limiter.checkAllowed("a@x.com")).doesNotThrowAnyException();
    }
}
