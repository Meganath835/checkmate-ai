package com.checkmateai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jayway.jsonpath.JsonPath;

/**
 * Accounts over real HTTP: real cookies, real CSRF checks, sessions stored in PostgreSQL.
 * Each {@link Browser} keeps its own cookies, like a separate browser.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String PASSWORD = "correct-horse-battery";

    static Browser first;
    static Browser second;
    static long firstPlayerId;

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    final class Browser {
        final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> get(String path) throws IOException, InterruptedException {
            return http.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        /** A POST as the frontend will send it: JSON body plus the CSRF cookie echoed in a header. */
        HttpResponse<String> post(String path, String json) throws IOException, InterruptedException {
            String token = csrfCookie();
            if (token == null) {
                get("/api/auth/csrf");
                token = csrfCookie();
            }
            return send(path, json, token);
        }

        HttpResponse<String> send(String path, String json, String csrf) throws IOException, InterruptedException {
            HttpRequest.Builder b = HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json == null ? "" : json));
            if (csrf != null) {
                b.header(SecurityConfig.CSRF_HEADER, csrf);
            }
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        }

        String csrfCookie() {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(c -> c.getName().equals("XSRF-TOKEN")).map(HttpCookie::getValue).findFirst().orElse(null);
        }

        boolean hasSessionCookie() {
            return cookies.getCookieStore().getCookies().stream().anyMatch(c -> c.getName().equals("CHECKMATE_SESSION"));
        }
    }

    URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    static String register(String email, String name) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"displayName\":\"" + name + "\"}";
    }

    static String login(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    static <T> T json(HttpResponse<String> r, String path) {
        return JsonPath.read(r.body(), path);
    }

    @Test
    @Order(1)
    void anonymousRequestsAreRejectedWithJson() throws Exception {
        Browser anon = new Browser();
        HttpResponse<String> games = anon.get("/api/games");
        assertThat(games.statusCode()).isEqualTo(401);
        assertThat((String) json(games, "$.code")).isEqualTo("UNAUTHENTICATED");
        assertThat(anon.get("/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(anon.get("/api/engine/status").statusCode()).isEqualTo(200);
        assertThat(anon.hasSessionCookie()).as("anonymous requests must not create sessions").isFalse();
    }

    @Test
    @Order(2)
    void changesWithoutTheCsrfTokenAreRejected() throws Exception {
        HttpResponse<String> r = new Browser().send("/api/auth/register", register("csrf@example.com", "X"), null);
        assertThat(r.statusCode()).isEqualTo(403);
        assertThat((String) json(r, "$.code")).isEqualTo("CSRF_INVALID");
        assertThat(jdbc.queryForObject("select count(*) from app_user", Integer.class)).isZero();
    }

    @Test
    @Order(3)
    void firstAccountTakesOverTheExistingProfileAndGetsASecureSession() throws Exception {
        long preAccountProfile = jdbc.queryForObject("select min(id) from player_profile", Long.class);
        first = new Browser();
        HttpResponse<String> r = first.post("/api/auth/register", register("  Alice@Example.COM ", "Alice"));

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat((String) json(r, "$.email")).isEqualTo("alice@example.com");
        assertThat((String) json(r, "$.displayName")).isEqualTo("Alice");
        firstPlayerId = ((Number) json(r, "$.playerId")).longValue();
        assertThat(firstPlayerId).isEqualTo(preAccountProfile);

        List<String> setCookies = r.headers().allValues("set-cookie");
        assertThat(setCookies).anySatisfy(c -> assertThat(c)
                .startsWith("CHECKMATE_SESSION=").contains("HttpOnly").containsIgnoringCase("SameSite=Lax"));

        assertThat((String) json(first.get("/api/profile"), "$.displayName")).isEqualTo("Alice");
        assertThat((String) json(first.get("/api/auth/me"), "$.email")).isEqualTo("alice@example.com");

        String hash = jdbc.queryForObject("select password_hash from app_user where email = 'alice@example.com'", String.class);
        assertThat(hash).startsWith("$2").doesNotContain(PASSWORD);
        assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class))
                .as("sessions are stored in PostgreSQL").isPositive();
    }

    @Test
    @Order(4)
    void anEmailCanOnlyBeRegisteredOnce() throws Exception {
        HttpResponse<String> r = new Browser().post("/api/auth/register", register("ALICE@example.com", "Copy"));
        assertThat(r.statusCode()).isEqualTo(409);
        assertThat((String) json(r, "$.code")).isEqualTo("EMAIL_TAKEN");
    }

    @Test
    @Order(5)
    void laterAccountsGetTheirOwnEmptyProfile() throws Exception {
        second = new Browser();
        HttpResponse<String> r = second.post("/api/auth/register", register("bob@example.com", "Bob"));
        assertThat(r.statusCode()).isEqualTo(201);
        long bobPlayer = ((Number) json(r, "$.playerId")).longValue();
        assertThat(bobPlayer).isNotEqualTo(firstPlayerId);
        assertThat(jdbc.queryForObject("select count(*) from player_settings where player_id = ?", Integer.class, bobPlayer))
                .isEqualTo(1);
        assertThat((String) json(second.get("/api/profile"), "$.displayName")).isEqualTo("Bob");
    }

    @Test
    @Order(6)
    void registrationValidatesInput() throws Exception {
        HttpResponse<String> shortPassword = new Browser().post("/api/auth/register",
                "{\"email\":\"carol@example.com\",\"password\":\"short\",\"displayName\":\"Carol\"}");
        assertThat(shortPassword.statusCode()).isEqualTo(400);
        HttpResponse<String> badEmail = new Browser().post("/api/auth/register", register("not-an-email", "Carol"));
        assertThat(badEmail.statusCode()).isEqualTo(400);
    }

    @Test
    @Order(7)
    void logoutEndsTheSession() throws Exception {
        assertThat(first.post("/api/auth/logout", null).statusCode()).isEqualTo(204);
        assertThat(first.get("/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(first.get("/api/games").statusCode()).isEqualTo(401);
    }

    @Test
    @Order(8)
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
        HttpResponse<String> wrong = first.post("/api/auth/login", login("alice@example.com", "wrong-password"));
        HttpResponse<String> unknown = first.post("/api/auth/login", login("nobody@example.com", "wrong-password"));
        assertThat(wrong.statusCode()).isEqualTo(401);
        assertThat(unknown.statusCode()).isEqualTo(401);
        assertThat((String) json(wrong, "$.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat((String) json(wrong, "$.message")).isEqualTo(json(unknown, "$.message"));
    }

    @Test
    @Order(9)
    void loginRestoresAccessToTheSameData() throws Exception {
        HttpResponse<String> r = first.post("/api/auth/login", login("ALICE@example.com", PASSWORD));
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(((Number) json(r, "$.playerId")).longValue()).isEqualTo(firstPlayerId);
        assertThat(first.get("/api/games").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select last_login_at is not null from app_user where email = 'alice@example.com'",
                Boolean.class)).isTrue();
    }

    @Test
    @Order(10)
    void repeatedWrongPasswordsLockTheAccountForAWhile() throws Exception {
        Browser attacker = new Browser();
        for (int i = 0; i < 5; i++) {
            assertThat(attacker.post("/api/auth/login", login("bob@example.com", "guess-" + i)).statusCode()).isEqualTo(401);
        }
        HttpResponse<String> locked = attacker.post("/api/auth/login", login("bob@example.com", PASSWORD));
        assertThat(locked.statusCode()).as("even the right password waits out the lock").isEqualTo(429);
        assertThat((String) json(locked, "$.code")).isEqualTo("TOO_MANY_ATTEMPTS");
        // Bob's existing session is unaffected.
        assertThat(second.get("/api/auth/me").statusCode()).isEqualTo(200);
    }
}
