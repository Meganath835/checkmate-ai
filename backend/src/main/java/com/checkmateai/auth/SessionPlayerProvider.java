package com.checkmateai.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.player.CurrentPlayerProvider;

/**
 * The player of the logged-in user. Every controller asks this for the player id, and every
 * service query filters by it, so one user can never reach another user's data.
 */
@Component
@ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SessionPlayerProvider implements CurrentPlayerProvider {

    @Override
    public long currentPlayerId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            return user.playerId();
        }
        // Normally unreachable: the security filter already rejects requests without a login.
        throw ApiException.unauthorized("UNAUTHENTICATED", "Log in to continue");
    }
}
