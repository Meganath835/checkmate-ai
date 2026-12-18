package com.checkmateai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.checkmateai.chess.BoardInspector;
import com.checkmateai.chess.SanCodec;
import com.checkmateai.coach.CoachModelClient;
import com.checkmateai.engine.ChessEngine;
import com.checkmateai.engine.EngineResult;
import com.github.bhlangonijr.chesslib.Bitboard;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import com.jayway.jsonpath.JsonPath;

/**
 * Full-stack test: real PostgreSQL (Testcontainers), real HTTP layer, real
 * analysis/intelligence/training pipeline. Stockfish and the LLM are replaced
 * by deterministic stubs so the test is fast and reproducible.
 */
@SpringBootTest
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class EndToEndIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final AtomicReference<String> lastSystemPrompt = new AtomicReference<>();

    @TestConfiguration
    public static class Stubs {

        /** Material-count "engine": deterministic, legal, and clearly not Stockfish. */
        @Bean
        @Primary
        ChessEngine stubEngine() {
            return new ChessEngine() {
                @Override
                public EngineResult analyse(String fen, int depth, int multiPv) {
                    Board b = BoardInspector.fromFen(fen);
                    List<EngineResult.Line> lines = new ArrayList<>();
                    List<Move> legal = b.legalMoves();
                    for (int i = 0; i < Math.min(multiPv, legal.size()); i++) {
                        Board after = b.clone();
                        after.doMove(legal.get(i));
                        int score = -material(after, after.getSideToMove()) - i * 40;
                        lines.add(new EngineResult.Line(i + 1, depth, score, null,
                                List.of(SanCodec.toUci(legal.get(i)))));
                    }
                    return new EngineResult(lines, lines.isEmpty() ? null : lines.get(0).firstMove());
                }

                @Override
                public String name() {
                    return "StubEngine";
                }

                @Override
                public EngineStatus status() {
                    return new EngineStatus(true, "StubEngine", "Ready");
                }
            };
        }

        @Bean
        @Primary
        CoachModelClient stubCoach() {
            return new CoachModelClient() {
                @Override
                public boolean configured() {
                    return true;
                }

                @Override
                public String model() {
                    return "stub-model";
                }

                @Override
                public Reply complete(String systemPrompt, List<Turn> conversation) {
                    lastSystemPrompt.set(systemPrompt);
                    return new Reply("**Engine facts**\nStub.\n\n**Coaching**\nStub advice.", "stub-model");
                }
            };
        }

        static int material(Board b, Side side) {
            int total = 0;
            for (var sq : Bitboard.bbToSquareList(b.getBitboard())) {
                var p = b.getPiece(sq);
                int v = BoardInspector.value(p.getPieceType()) * 100;
                total += p.getPieceSide() == side ? v : -v;
            }
            return total;
        }
    }

    static final String PGN = """
            [White "tester"]
            [Black "opponent_a"]
            [Result "0-1"]
            [Date "2026.01.01"]

            1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0

            [White "opponent_b"]
            [Black "tester"]
            [Result "1-0"]
            [Date "2026.01.02"]

            1. d4 d5 2. c4 e6 3. Nc3 Nf6 4. Bg5 Be7 *

            [White "tester"]
            [Black "opponent_c"]
            [Result "*"]
            [Date "2026.01.03"]

            1. Nf3 d5 2. g3 c5 3. Bg2 Nc6 *
            """;

    @Autowired
    WebApplicationContext context;

    /** Every request runs as the account registered once below, with a CSRF token. */
    MockMvc mvc;

    static MockHttpSession session;

    @BeforeEach
    void loggedIn() throws Exception {
        if (session == null) {
            MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            MvcResult registered = anonymous.perform(post("/api/auth/register").with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"tester@example.com\",\"password\":\"correct-horse-battery\",\"displayName\":\"Tester\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            session = (MockHttpSession) registered.getRequest().getSession(false);
        }
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").session(session).with(csrf()))
                .build();
    }

    @Test
    @Order(1)
    void profileAndSettingsWorkForTheLoggedInUserAndValidateInput() throws Exception {
        // The first account took over the pre-account profile and renamed it.
        mvc.perform(get("/api/profile")).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Tester"));
        mvc.perform(put("/api/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Tester\",\"rating\":50,\"usernames\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"explanationLevel\":\"BEGINNER\",\"coachVerbosity\":\"CONCISE\",\"analysisDepth\":12,"
                                + "\"showCoordinates\":true,\"autoAnalyze\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.analysisDepth").value(12));
    }

    @Test
    @Order(2)
    void importsValidatesAndDeduplicates() throws Exception {
        var file = new MockMultipartFile("file", "games.pgn", "text/plain", PGN.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/imports").file(file).param("username", "tester"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gamesFound").value(3))
                .andExpect(jsonPath("$.imported").value(3))
                .andExpect(jsonPath("$.unresolvedSide").value(0));
        mvc.perform(multipart("/api/imports").file(file))
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.duplicates").value(3));
        mvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "x.exe", "application/octet-stream", new byte[]{1, 2})))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FILE_TYPE"));
        mvc.perform(get("/api/profile")).andExpect(jsonPath("$.usernames[0]").value("tester"));
    }

    @Test
    @Order(3)
    void analysisRunsAutomaticallyAndFeedsTheProfile() throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            String active = mvc.perform(get("/api/analysis/jobs?active=true")).andReturn().getResponse().getContentAsString();
            if (active.equals("[]")) {
                break;
            }
            Thread.sleep(250);
        }
        String games = mvc.perform(get("/api/games")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(games, "$.total")).isEqualTo(3);
        List<String> statuses = JsonPath.read(games, "$.items[*].analysisStatus");
        assertThat(statuses).containsOnly("DONE");

        int firstId = JsonPath.<List<Integer>>read(games, "$.items[?(@.white == 'tester' && @.result == '1-0')].id").get(0);
        mvc.perform(get("/api/games/" + firstId + "/analysis")).andExpect(status().isOk())
                .andExpect(jsonPath("$.engineName").value("StubEngine"))
                .andExpect(jsonPath("$.moves.length()").value(7))
                .andExpect(jsonPath("$.moves[6].san").value("Qxf7#"));

        mvc.perform(get("/api/intelligence")).andExpect(status().isOk())
                .andExpect(jsonPath("$.gamesAnalyzed").value(3))
                .andExpect(jsonPath("$.movesAnalyzed").isNumber());
        mvc.perform(get("/api/progress")).andExpect(status().isOk()).andExpect(jsonPath("$.gamesAnalyzed").value(3));
        mvc.perform(get("/api/dashboard")).andExpect(status().isOk()).andExpect(jsonPath("$.counts.gamesAnalyzed").value(3));
        mvc.perform(get("/api/training/overview")).andExpect(status().isOk());
    }

    @Test
    @Order(4)
    void coachReceivesGroundedContextAndStoresTheExchange() throws Exception {
        String games = mvc.perform(get("/api/games")).andReturn().getResponse().getContentAsString();
        int gameId = JsonPath.<List<Integer>>read(games, "$.items[?(@.white == 'tester' && @.result == '1-0')].id").get(0);
        String conv = mvc.perform(post("/api/coach/conversations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":" + gameId + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int convId = JsonPath.read(conv, "$.id");

        mvc.perform(post("/api/coach/conversations/" + convId + "/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Why did my opponent lose?\",\"focusPly\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply.role").value("assistant"))
                .andExpect(jsonPath("$.reply.model").value("stub-model"));

        String prompt = lastSystemPrompt.get();
        assertThat(prompt).contains("ESTABLISHED WEAKNESSES").contains("SELECTED GAME #" + gameId)
                .contains("Stockfish: StubEngine").contains("FOCUS MOVE").contains("Qxf7#")
                .contains("Never calculate, guess or invent evaluations")
                .contains("a beginner"); // explanation level from settings

        mvc.perform(get("/api/coach/conversations/" + convId)).andExpect(jsonPath("$.messages.length()").value(2));
        mvc.perform(post("/api/coach/conversations/" + convId + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"\"}")).andExpect(status().isBadRequest());
    }

    @Test
    @Order(5)
    void ownershipNotFoundAndDeletion() throws Exception {
        mvc.perform(get("/api/games/999999")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/intelligence/patterns/999999")).andExpect(status().isNotFound());
        mvc.perform(post("/api/training/puzzles/999999/check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"moves\":[\"e2e4\"]}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/training/puzzles/1/check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"moves\":[\"not-a-move\"]}")).andExpect(status().isBadRequest());

        String games = mvc.perform(get("/api/games")).andReturn().getResponse().getContentAsString();
        int id = JsonPath.<List<Integer>>read(games, "$.items[*].id").get(0);
        mvc.perform(patch("/api/games/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"playerColor\":\"PURPLE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/games/" + id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/games/" + id)).andExpect(status().isNotFound());
    }
}
