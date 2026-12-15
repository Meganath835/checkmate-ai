package com.checkmateai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jayway.jsonpath.JsonPath;

/**
 * Two accounts, one database: Alice imports and analyses games, talks to the coach and gets
 * puzzles; Bob must not be able to list, open, change, analyse, delete or train on any of it.
 * Every "not yours" answer is 404, the same as "doesn't exist", so ids can't be probed either.
 */
@SpringBootTest
@Testcontainers
@Import(EndToEndIntegrationTest.Stubs.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AccountIsolationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static MockHttpSession aliceSession;
    static MockHttpSession bobSession;
    static long alicePlayer;

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    MockMvc alice;
    MockMvc bob;

    @BeforeEach
    void accounts() throws Exception {
        if (aliceSession == null) {
            aliceSession = register("alice@example.com", "Alice");
            bobSession = register("bob@example.com", "Bob");
            alicePlayer = jdbc.queryForObject("select player_id from app_user where email = 'alice@example.com'", Long.class);
        }
        alice = as(aliceSession);
        bob = as(bobSession);
    }

    MockHttpSession register(String email, String name) throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        return (MockHttpSession) anonymous.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\",\"displayName\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getRequest().getSession(false);
    }

    MockMvc as(MockHttpSession session) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").session(session).with(csrf()))
                .build();
    }

    List<Long> alicesIds(String table) {
        return jdbc.queryForList("select id from " + table + " where player_id = ? order by id", Long.class, alicePlayer);
    }

    static MockMultipartFile pgn() {
        return new MockMultipartFile("file", "games.pgn", "text/plain", EndToEndIntegrationTest.PGN.getBytes(StandardCharsets.UTF_8));
    }

    void waitForAnalysis(MockMvc user) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            String active = user.perform(get("/api/analysis/jobs?active=true")).andReturn().getResponse().getContentAsString();
            if (active.equals("[]")) {
                return;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("analysis did not finish");
    }

    @Test
    @Order(1)
    void aliceBuildsUpData() throws Exception {
        alice.perform(multipart("/api/imports").file(pgn()).param("username", "tester"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.imported").value(3));
        waitForAnalysis(alice);
        long gameId = alicesIds("game").get(0);
        alice.perform(post("/api/coach/conversations").contentType(MediaType.APPLICATION_JSON).content("{\"gameId\":" + gameId + "}"))
                .andExpect(status().isCreated());

        assertThat(alicesIds("game")).hasSize(3);
        assertThat(alicesIds("coach_conversation")).hasSize(1);

        // The stub engine is too crude to produce recurring patterns or verified puzzles, so give Alice one
        // of each directly; otherwise the pattern and puzzle checks below would have nothing to probe.
        jdbc.update("""
                insert into weakness_pattern (player_id, code, category, title, description, occurrences, distinct_games,
                    opportunities, rate, confidence, status)
                values (?, 'HUNG_PIECE', 'TACTICAL', 'Leaving pieces unprotected', 'test', 3, 3, 10, 0.3, 'LOW', 'EMERGING')""",
                alicePlayer);
        jdbc.update("""
                insert into puzzle (player_id, game_id, ply, fen, solution, player_moves, theme, phase, piece,
                    source_classification, played_move_uci, validated_depth)
                select ?, m.game_id, m.ply, m.fen_before, m.uci, 1, 'TACTICAL', 'OPENING', 'PAWN', 'MISTAKE', m.uci, 20
                from game_move m where m.game_id = ? and m.ply = 1""",
                alicePlayer, gameId);
        assertThat(alicesIds("weakness_pattern")).hasSize(1);
        assertThat(alicesIds("puzzle")).hasSize(1);
        alice.perform(get("/api/training/puzzles/" + alicesIds("puzzle").get(0))).andExpect(status().isOk());
        alice.perform(get("/api/intelligence/patterns/" + alicesIds("weakness_pattern").get(0))).andExpect(status().isOk());
        System.out.printf("Alice owns %d games, %d patterns, %d puzzles, %d coach chats%n", alicesIds("game").size(),
                alicesIds("weakness_pattern").size(), alicesIds("puzzle").size(), alicesIds("coach_conversation").size());
    }

    @Test
    @Order(2)
    void bobSeesNoneOfItInAnyList() throws Exception {
        bob.perform(get("/api/games")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        bob.perform(get("/api/imports")).andExpect(jsonPath("$.length()").value(0));
        bob.perform(get("/api/analysis/jobs")).andExpect(jsonPath("$.length()").value(0));
        bob.perform(get("/api/intelligence")).andExpect(jsonPath("$.gamesAnalyzed").value(0));
        bob.perform(get("/api/progress")).andExpect(jsonPath("$.gamesAnalyzed").value(0));
        bob.perform(get("/api/dashboard")).andExpect(jsonPath("$.counts.gamesAnalyzed").value(0));
        bob.perform(get("/api/training/overview")).andExpect(jsonPath("$.totalPuzzles").value(0));
        bob.perform(get("/api/training/puzzles")).andExpect(jsonPath("$.length()").value(0));
        bob.perform(get("/api/coach/conversations")).andExpect(jsonPath("$.length()").value(0));
        bob.perform(get("/api/profile")).andExpect(jsonPath("$.displayName").value("Bob"))
                .andExpect(jsonPath("$.usernames.length()").value(0));
    }

    @Test
    @Order(3)
    void bobCannotOpenChangeOrDeleteAlicesGames() throws Exception {
        for (long id : alicesIds("game")) {
            bob.perform(get("/api/games/" + id)).andExpect(status().isNotFound());
            bob.perform(get("/api/games/" + id + "/analysis")).andExpect(status().isNotFound());
            bob.perform(patch("/api/games/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"playerColor\":\"WHITE\"}"))
                    .andExpect(status().isNotFound());
            bob.perform(delete("/api/games/" + id)).andExpect(status().isNotFound());
        }
        String ids = alicesIds("game").toString();
        bob.perform(post("/api/analysis/jobs").contentType(MediaType.APPLICATION_JSON).content("{\"gameIds\":" + ids + ",\"force\":true}"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from analysis_job where player_id <> ?", Integer.class, alicePlayer))
                .as("no job was created for Bob").isZero();
        bob.perform(post("/api/coach/conversations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":" + alicesIds("game").get(0) + "}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(4)
    void bobCannotReachAlicesPatternsPuzzlesOrCoachChats() throws Exception {
        for (long id : alicesIds("weakness_pattern")) {
            bob.perform(get("/api/intelligence/patterns/" + id)).andExpect(status().isNotFound());
        }
        for (long id : alicesIds("puzzle")) {
            bob.perform(get("/api/training/puzzles/" + id)).andExpect(status().isNotFound());
            bob.perform(post("/api/training/puzzles/" + id + "/check").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"moves\":[\"e2e4\"]}")).andExpect(status().isNotFound());
            bob.perform(post("/api/training/puzzles/" + id + "/reveal").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isNotFound());
        }
        for (long id : alicesIds("coach_conversation")) {
            bob.perform(get("/api/coach/conversations/" + id)).andExpect(status().isNotFound());
            bob.perform(post("/api/coach/conversations/" + id + "/messages").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"content\":\"What did Alice ask?\"}")).andExpect(status().isNotFound());
            bob.perform(delete("/api/coach/conversations/" + id)).andExpect(status().isNotFound());
        }
    }

    @Test
    @Order(5)
    void bobsOwnDataIsSeparateAndAlicesIsUntouched() throws Exception {
        // The same PGN is new for Bob: duplicate detection is per player, not global.
        bob.perform(multipart("/api/imports").file(pgn()).param("username", "tester"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.imported").value(3));
        waitForAnalysis(bob);
        String bobsGames = bob.perform(get("/api/games")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(bobsGames, "$.total")).isEqualTo(3);
        assertThat(JsonPath.<List<Integer>>read(bobsGames, "$.items[*].id"))
                .doesNotContainAnyElementsOf(alicesIds("game").stream().map(Long::intValue).toList());

        alice.perform(get("/api/games")).andExpect(jsonPath("$.total").value(3));
        alice.perform(get("/api/coach/conversations")).andExpect(jsonPath("$.length()").value(1));
        alice.perform(get("/api/training/overview")).andExpect(status().isOk());
    }
}
