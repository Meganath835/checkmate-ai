package com.checkmateai.scoresheet.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.checkmateai.EndToEndIntegrationTest;
import com.jayway.jsonpath.JsonPath;

/** Saved templates and PDF downloads over the real HTTP layer, with accounts on. */
@SpringBootTest
@Testcontainers
@Import(EndToEndIntegrationTest.Stubs.class)
class TemplateIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static MockHttpSession alice;
    static MockHttpSession bob;

    @Autowired
    WebApplicationContext context;

    @BeforeEach
    void register() throws Exception {
        if (alice == null) {
            alice = registerUser("alice-templates@example.com");
            bob = registerUser("bob-templates@example.com");
        }
    }

    MockHttpSession registerUser(String email) throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        return (MockHttpSession) anonymous.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\",\"displayName\":\"T\"}"))
                .andExpect(status().isCreated())
                .andReturn().getRequest().getSession(false);
    }

    MockMvc as(MockHttpSession session) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").session(session).with(csrf())).build();
    }

    static final String CLUB = """
            {"name":"Club night","config":{"title":"Riverside Club","moves":60,"columns":2,
             "fields":["EVENT","WHITE","BLACK","RESULT"],"notes":false,"signatures":true}}""";

    @Test
    void templatesNeedALogin() throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        anonymous.perform(get("/api/scoresheet-templates")).andExpect(status().isUnauthorized());
        anonymous.perform(post("/api/scoresheet-templates/pdf").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void saveListEditDownloadAndDelete() throws Exception {
        MockMvc user = as(alice);
        String body = user.perform(post("/api/scoresheet-templates").contentType(MediaType.APPLICATION_JSON).content(CLUB))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Club night"))
                .andExpect(jsonPath("$.config.fields.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(body, "$.id");

        user.perform(get("/api/scoresheet-templates"))
                .andExpect(jsonPath("$[?(@.id == " + id + ")].config.title").value("Riverside Club"));

        user.perform(put("/api/scoresheet-templates/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(CLUB.replace("\"columns\":2", "\"columns\":3").replace("Club night", "Rapid")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Rapid"))
                .andExpect(jsonPath("$.config.columns").value(3));

        byte[] pdf = user.perform(get("/api/scoresheet-templates/" + id + "/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("Rapid.pdf")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");

        user.perform(delete("/api/scoresheet-templates/" + id)).andExpect(status().isNoContent());
        user.perform(get("/api/scoresheet-templates/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void previewPdfForUnsavedSettings() throws Exception {
        byte[] pdf = as(alice).perform(post("/api/scoresheet-templates/pdf").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Preview\",\"moves\":40,\"columns\":1,\"fields\":[\"WHITE\"],\"notes\":false,\"signatures\":false}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    void settingsThatDontFitOrAreInvalidAreRefused() throws Exception {
        MockMvc user = as(alice);
        user.perform(post("/api/scoresheet-templates/pdf").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"moves\":80,\"columns\":1}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LAYOUT_TOO_TIGHT"));
        user.perform(post("/api/scoresheet-templates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"config\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TEMPLATE"));
        user.perform(post("/api/scoresheet-templates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Big\",\"config\":{\"moves\":55}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TEMPLATE"));
    }

    @Test
    void anotherPlayersTemplateIsNotVisible() throws Exception {
        String body = as(alice).perform(post("/api/scoresheet-templates").contentType(MediaType.APPLICATION_JSON).content(CLUB))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(body, "$.id");

        MockMvc other = as(bob);
        other.perform(get("/api/scoresheet-templates/" + id)).andExpect(status().isNotFound());
        other.perform(get("/api/scoresheet-templates/" + id + "/pdf")).andExpect(status().isNotFound());
        other.perform(delete("/api/scoresheet-templates/" + id)).andExpect(status().isNotFound());
        other.perform(get("/api/scoresheet-templates"))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
    }
}
