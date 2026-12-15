package com.checkmateai.auth;

import java.io.IOException;
import java.time.Instant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Who may call what.
 *
 * <p>With {@code checkmate.auth.enabled=true} (the default) every {@code /api} endpoint needs a
 * logged-in session, except register, login, the CSRF token and the engine status. Sessions are
 * HttpOnly cookies backed by PostgreSQL. Requests that change data must echo the
 * {@code XSRF-TOKEN} cookie in an {@code X-XSRF-TOKEN} header (double-submit CSRF protection).
 *
 * <p>With it false, the app runs as before accounts existed: one local player, no login.
 */
@Configuration
public class SecurityConfig {

    static final String CSRF_HEADER = "X-XSRF-TOKEN";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Checks passwords; also tells Spring Boot not to create its default in-memory user. */
    @Bean
    AuthenticationProvider passwordAuthenticationProvider(AccountDetailsService accounts, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(encoder);
        return provider;
    }

    @Bean
    @ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "true", matchIfMissing = true)
    CsrfTokenRepository csrfTokenRepository() {
        // Readable by the frontend's JavaScript on purpose: it copies the value into the header.
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookieCustomizer(c -> c.path("/").sameSite("Lax"));
        return repo;
    }

    @Bean
    @ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "true", matchIfMissing = true)
    SecurityFilterChain accountSecurity(HttpSecurity http, CsrfTokenRepository csrfTokens) throws Exception {
        // Plain (unmasked) tokens, loaded on every request so the cookie is always present for the SPA.
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
                .csrf(c -> c.csrfTokenRepository(csrfTokens).csrfTokenRequestHandler(csrfHandler))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/api/engine/status").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                writeError(res, 401, "UNAUTHENTICATED", "Log in to continue"))
                        .accessDeniedHandler((req, res, ex) -> {
                            if (ex instanceof CsrfException) {
                                writeError(res, 403, "CSRF_INVALID", "Missing or invalid CSRF token; reload the page and try again");
                            } else {
                                writeError(res, 403, "FORBIDDEN", "Not allowed");
                            }
                        }))
                // A JSON API: no login form, no browser password pop-up, no redirects.
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // Don't create sessions just to remember where an anonymous request was going.
                .requestCache(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "false")
    SecurityFilterChain singlePlayerSecurity(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /** Same JSON shape as {@code ApiError}, for failures that happen before any controller runs. */
    static void writeError(HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"status\":" + status + ",\"code\":\"" + code + "\",\"message\":\"" + message
                + "\",\"details\":[],\"timestamp\":\"" + Instant.now() + "\"}");
    }
}
