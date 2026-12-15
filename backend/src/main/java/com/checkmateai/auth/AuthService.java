package com.checkmateai.auth;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.auth.AccountDetailsService.AccountDetails;
import com.checkmateai.common.error.ApiException;

/**
 * Registration and login. Session handling stays in {@link AuthController}; this class only
 * decides who the user is.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final int MIN_PASSWORD = 8;
    /** BCrypt only looks at the first 72 bytes; longer passwords are rejected rather than silently cut. */
    static final int MAX_PASSWORD_BYTES = 72;

    /** What the app shows about the logged-in user. The display name comes from the player profile. */
    public record Account(String email, String displayName, long playerId) {
    }

    private final AppUserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final AuthenticationProvider passwords;
    private final LoginAttemptLimiter limiter;

    AuthService(AppUserRepository users, JdbcTemplate jdbc, PasswordEncoder encoder,
                AuthenticationProvider passwords, LoginAttemptLimiter limiter) {
        this.users = users;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.passwords = passwords;
        this.limiter = limiter;
    }

    static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Creates an account and its own empty player profile. The very first account instead takes
     * over the profile that existed before accounts did, so data imported in single-player mode
     * is kept.
     */
    @Transactional
    public AuthUser register(String email, String password, String displayName) {
        String normalized = normalizeEmail(email);
        String name = displayName.trim();
        checkPassword(password);
        if (users.existsByEmail(normalized)) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
        long playerId = claimPreAccountProfile(name);
        try {
            AppUser user = users.saveAndFlush(new AppUser(normalized, encoder.encode(password), playerId));
            return user.toAuthUser();
        } catch (DataIntegrityViolationException e) {
            // Two registrations raced for the same email (or the same pre-account profile).
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
    }

    /** Checks the password; throws 401 for any wrong email/password pair and 429 while locked. */
    @Transactional
    public AuthUser login(String email, String password) {
        String normalized = normalizeEmail(email);
        limiter.checkAllowed(normalized);
        Authentication result;
        try {
            result = passwords.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(normalized, password));
        } catch (AuthenticationException e) {
            limiter.failed(normalized);
            // Same answer whether the email exists or not, so accounts can't be discovered this way.
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Email or password is incorrect");
        }
        limiter.succeeded(normalized);
        AppUser user = ((AccountDetails) result.getPrincipal()).user();
        users.recordLogin(user.getId(), Instant.now());
        return user.toAuthUser();
    }

    @Transactional(readOnly = true)
    public Optional<Account> account(long userId) {
        return jdbc.query("""
                select u.email, p.display_name, u.player_id
                from app_user u join player_profile p on p.id = u.player_id
                where u.id = ?""",
                rs -> rs.next()
                        ? Optional.of(new Account(rs.getString(1), rs.getString(2), rs.getLong(3)))
                        : Optional.empty(),
                userId);
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw ApiException.badRequest("WEAK_PASSWORD", "Password must be at least " + MIN_PASSWORD + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw ApiException.badRequest("PASSWORD_TOO_LONG", "Password must be at most " + MAX_PASSWORD_BYTES + " bytes");
        }
        if (password.isBlank()) {
            throw ApiException.badRequest("WEAK_PASSWORD", "Password cannot be only spaces");
        }
    }

    /** The pre-account profile for the first user, otherwise a brand-new profile. Returns its id. */
    private long claimPreAccountProfile(String displayName) {
        if (users.count() == 0) {
            Long existing = jdbc.queryForObject("""
                    select min(p.id) from player_profile p
                    where not exists (select 1 from app_user u where u.player_id = p.id)""", Long.class);
            if (existing != null) {
                jdbc.update("update player_profile set display_name = ?, updated_at = now() where id = ?", displayName, existing);
                log.info("First account takes over the existing player profile {} and its data", existing);
                return existing;
            }
        }
        Long id = jdbc.queryForObject("insert into player_profile (display_name) values (?) returning id", Long.class, displayName);
        jdbc.update("insert into player_settings (player_id) values (?)", id);
        return id;
    }
}
