package com.checkmateai.scoresheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.checkmateai.EndToEndIntegrationTest;
import com.checkmateai.scoresheet.ScoresheetReader.Row;
import com.checkmateai.scoresheet.ScoresheetReader.Sheet;
import com.jayway.jsonpath.JsonPath;

/**
 * Upload photo -> (stub) reader -> chess-rule correction -> draft -> normal PGN import,
 * over the real HTTP layer with accounts on. Gemini is replaced by a stub, so no API calls.
 */
@SpringBootTest
@Testcontainers
@Import({EndToEndIntegrationTest.Stubs.class, ScoresheetIntegrationTest.StubReader.class})
class ScoresheetIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final AtomicReference<Sheet> nextSheet = new AtomicReference<>();
    static final AtomicInteger reads = new AtomicInteger();
    static MockHttpSession session;

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 1, 2, 3};

    @TestConfiguration
    static class StubReader {
        @Bean
        @Primary
        ScoresheetReader stubScoresheetReader() {
            return new ScoresheetReader() {
                @Override
                public boolean configured() {
                    return true;
                }

                @Override
                public String provider() {
                    return "stub";
                }

                @Override
                public String model() {
                    return "stub-model";
                }

                @Override
                public Sheet read(byte[] image, ImageType type) {
                    reads.incrementAndGet();
                    return nextSheet.get();
                }
            };
        }
    }

    @Autowired
    WebApplicationContext context;

    MockMvc user;

    @BeforeEach
    void login() throws Exception {
        if (session == null) {
            MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            session = (MockHttpSession) anonymous.perform(post("/api/auth/register").with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"scanner@example.com\",\"password\":\"correct-horse-battery\",\"displayName\":\"Scanner\"}"))
                    .andExpect(status().isCreated())
                    .andReturn().getRequest().getSession(false);
        }
        user = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").session(session).with(csrf()))
                .build();
    }

    static MockMultipartFile photo(byte[] bytes) {
        return new MockMultipartFile("file", "sheet.png", "image/png", bytes);
    }

    @Test
    void scanRequiresLogin() throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        anonymous.perform(multipart("/api/scoresheets/read").file(photo(PNG)).with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void statusSaysWhichReaderIsUsedWithoutTheKey() throws Exception {
        user.perform(get("/api/scoresheets/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.provider").value("stub"))
                .andExpect(jsonPath("$.maxImageMb").value(10))
                .andExpect(jsonPath("$.apiKey").doesNotExist());
    }

    @Test
    void scannedGameIsCorrectedAndImportsThroughTheNormalPgnImport() throws Exception {
        nextSheet.set(new Sheet(true, "Alice Scan", "Bob Scan", "Club night", "17/12/2026", "1-0", List.of(
                new Row(1, "e4", "e5", false, false),
                new Row(2, "Nf3", "Nc6", false, false),
                new Row(3, "Bb5", "a6", false, false),
                new Row(4, "Ba4", "Nfb", false, false),
                new Row(5, "0-0", "Be7", false, false))));

        String body = user.perform(multipart("/api/scoresheets/read").file(photo(PNG)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headers.white").value("Alice Scan"))
                .andExpect(jsonPath("$.headers.date").value("2026.12.17"))
                .andExpect(jsonPath("$.counts.ok").value(9))
                .andExpect(jsonPath("$.counts.corrected").value(1))
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.moves[7].read").value("Nfb"))
                .andExpect(jsonPath("$.moves[7].san").value("Nf6"))
                .andExpect(jsonPath("$.moves[7].status").value("CORRECTED"))
                .andReturn().getResponse().getContentAsString();
        String pgn = JsonPath.read(body, "$.pgn");
        assertThat(pgn).contains("[White \"Alice Scan\"]", "4. Ba4 Nf6 5. O-O Be7 1-0");

        user.perform(multipart("/api/imports")
                        .file(new MockMultipartFile("file", "scan.pgn", "text/plain", pgn.getBytes(StandardCharsets.UTF_8)))
                        .param("username", "Alice Scan"))
                .andExpect(status().isCreated());
        user.perform(get("/api/games"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].white").value("Alice Scan"));
    }

    @Test
    void nonImagesAndNonScoresheetsAreRejectedClearly() throws Exception {
        int before = reads.get();
        user.perform(multipart("/api/scoresheets/read")
                        .file(new MockMultipartFile("file", "sheet.png", "image/png", "1. e4 e5 2. Nf3".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_IMAGE"));
        assertThat(reads.get()).as("a non-image is never sent to the reader").isEqualTo(before);

        nextSheet.set(new Sheet(false, "", "", "", "", "", List.of()));
        user.perform(multipart("/api/scoresheets/read").file(photo(PNG)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOT_A_SCORESHEET"));
    }

    @Test
    void editedMovesCanBeCheckedAgain() throws Exception {
        user.perform(post("/api/scoresheets/validate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"headers\":{\"white\":\"A\",\"black\":\"B\",\"event\":\"\",\"date\":\"\",\"result\":\"\"},"
                                + "\"moves\":[{\"text\":\"e4\"},{\"text\":\"e5\"},{\"text\":\"zzzz\"},{\"text\":\"Nc6\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.counts.unclear").value(1))
                .andExpect(jsonPath("$.counts.unchecked").value(1))
                .andExpect(jsonPath("$.moves[2].status").value("UNCLEAR"))
                .andExpect(jsonPath("$.pgn").value(org.hamcrest.Matchers.containsString("1. e4 e5 *")));

        user.perform(post("/api/scoresheets/validate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"moves\":[{\"text\":\"e4\"},{\"text\":\"e5\"},{\"text\":\"Qh5\"},{\"text\":\"Nc6\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(true));

        // A move the player hasn't confirmed stays flagged even though it is legal.
        user.perform(post("/api/scoresheets/validate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"moves\":[{\"text\":\"e4\"},{\"text\":\"c5\",\"unclear\":true}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.moves[1].status").value("UNCLEAR"))
                .andExpect(jsonPath("$.moves[1].san").value("c5"));
    }
}
