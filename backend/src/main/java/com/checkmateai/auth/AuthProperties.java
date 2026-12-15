package com.checkmateai.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param enabled          when false the app runs in the old single-local-player mode with no login
 * @param maxFailedLogins  failed logins for one email before it is locked for {@code lockoutMinutes}
 * @param lockoutMinutes   how long a locked email must wait
 */
@ConfigurationProperties(prefix = "checkmate.auth")
public record AuthProperties(boolean enabled, int maxFailedLogins, int lockoutMinutes) {

    public AuthProperties {
        maxFailedLogins = maxFailedLogins <= 0 ? 5 : maxFailedLogins;
        lockoutMinutes = lockoutMinutes <= 0 ? 15 : lockoutMinutes;
    }
}
