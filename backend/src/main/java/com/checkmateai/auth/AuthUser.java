package com.checkmateai.auth;

import java.io.Serial;
import java.io.Serializable;

/**
 * The logged-in user, as stored in the session (and so in PostgreSQL). Deliberately holds no
 * password hash or other secret: only the ids needed to scope every request to one player.
 */
public record AuthUser(long userId, long playerId, String email) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
