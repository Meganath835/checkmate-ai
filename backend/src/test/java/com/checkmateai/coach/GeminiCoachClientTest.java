package com.checkmateai.coach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.checkmateai.coach.CoachModelClient.Reply;
import com.checkmateai.coach.CoachModelClient.Turn;
import com.checkmateai.common.error.ApiException;
import com.sun.net.httpserver.HttpServer;

/** Talks to a fake Gemini endpoint on localhost: no real API calls, no key needed. */
class GeminiCoachClientTest {

    HttpServer server;
    final AtomicReference<String> seenKey = new AtomicReference<>();
    final AtomicReference<String> seenPath = new AtomicReference<>();
    final AtomicReference<String> seenBody = new AtomicReference<>();
    final AtomicInteger calls = new AtomicInteger();
    final java.util.List<String> paths = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Fallback models for the next client; null = none. */
    String fallbacks;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    /** Replies with the given (status, body) pairs in turn; the last one repeats. */
    GeminiCoachClient clientReplying(Object... statusBodyPairs) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int i = Math.min(calls.getAndIncrement(), statusBodyPairs.length / 2 - 1);
            seenKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            seenPath.set(exchange.getRequestURI().toString());
            paths.add(exchange.getRequestURI().toString());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = ((String) statusBodyPairs[i * 2 + 1]).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders((Integer) statusBodyPairs[i * 2], bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
        return new GeminiCoachClient(new CoachProperties.Gemini("test-key", "gemini-test", base, 5, fallbacks), 4000);
    }

    static String reply(String text, String finishReason) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + escaped + "\"}]},\"finishReason\":\""
                + finishReason + "\"}]}";
    }

    static final List<Turn> CONVERSATION = List.of(
            new Turn("user", "Why was 12...Nxe4 a mistake?"),
            new Turn("assistant", "It loses a piece."),
            new Turn("user", "What should I have played?"));

    @Test
    void sendsSystemPromptAndConversationAndReturnsTheAnswer() throws IOException {
        GeminiCoachClient client = clientReplying(200, reply("**Engine facts**\nPlay ...d5.", "STOP"));

        Reply r = client.complete("You are a chess coach.", CONVERSATION);

        assertThat(r.text()).isEqualTo("**Engine facts**\nPlay ...d5.");
        assertThat(r.model()).isEqualTo("gemini-test");
        assertThat(seenKey.get()).isEqualTo("test-key");
        assertThat(seenPath.get()).isEqualTo("/v1beta/models/gemini-test:generateContent");
        assertThat(seenPath.get()).doesNotContain("key=");
        assertThat(seenBody.get())
                .contains("\"systemInstruction\"", "You are a chess coach.")
                .contains("\"role\":\"model\"", "It loses a piece.")
                .contains("What should I have played?")
                .contains("\"maxOutputTokens\":4000");
    }

    @Test
    void thoughtPartsAreLeftOut() throws IOException {
        String body = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"thinking...\",\"thought\":true},"
                + "{\"text\":\"The answer.\"}]},\"finishReason\":\"STOP\"}]}";
        GeminiCoachClient client = clientReplying(200, body);

        assertThat(client.complete("s", CONVERSATION).text()).isEqualTo("The answer.");
    }

    @Test
    void cutOffAnswerIsKeptWithANote() throws IOException {
        GeminiCoachClient client = clientReplying(200, reply("A long answer", "MAX_TOKENS"));

        assertThat(client.complete("s", CONVERSATION).text()).startsWith("A long answer").contains("cut short");
    }

    @Test
    void busyProviderIsRetriedOnceThenSucceeds() throws IOException {
        GeminiCoachClient.RETRY_DELAY_MS = 0;
        GeminiCoachClient client = clientReplying(503, "{\"error\":{}}", 200, reply("Back again.", "STOP"));

        assertThat(client.complete("s", CONVERSATION).text()).isEqualTo("Back again.");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void busyTwiceGivesAClearBusyError() throws IOException {
        GeminiCoachClient.RETRY_DELAY_MS = 0;
        GeminiCoachClient client = clientReplying(503, "{\"error\":{}}");

        assertThatThrownBy(() -> client.complete("s", CONVERSATION))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("COACH_BUSY");
    }

    @Test
    void busyOrOverQuotaModelFallsBackToTheNextModel() throws IOException {
        fallbacks = "gemini-lite, gemini-old";
        GeminiCoachClient client = clientReplying(503, "{\"error\":{}}", 429, "{\"error\":{}}",
                200, reply("From the third model.", "STOP"));

        Reply r = client.complete("s", CONVERSATION);

        assertThat(r.text()).isEqualTo("From the third model.");
        assertThat(r.model()).isEqualTo("gemini-old");
        assertThat(paths).containsExactly("/v1beta/models/gemini-test:generateContent",
                "/v1beta/models/gemini-lite:generateContent", "/v1beta/models/gemini-old:generateContent");
    }

    @Test
    void otherErrorsDoNotFallBack() throws IOException {
        fallbacks = "gemini-lite";
        GeminiCoachClient client = clientReplying(403, "{\"error\":{}}", 200, reply("never", "STOP"));

        assertThatThrownBy(() -> client.complete("s", CONVERSATION)).extracting("code").isEqualTo("COACH_AUTH_FAILED");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void everyModelBusyGivesTheBusyError() throws IOException {
        fallbacks = "gemini-lite";
        GeminiCoachClient client = clientReplying(503, "{\"error\":{}}");

        assertThatThrownBy(() -> client.complete("s", CONVERSATION)).extracting("code").isEqualTo("COACH_BUSY");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void providerErrorsMapToClearCodes() throws IOException {
        assertThat(GeminiCoachClient.httpError(400, "{\"error\":{\"message\":\"API key not valid.\"}}").getCode())
                .isEqualTo("COACH_AUTH_FAILED");
        assertThat(GeminiCoachClient.httpError(403, "").getCode()).isEqualTo("COACH_AUTH_FAILED");
        assertThat(GeminiCoachClient.httpError(404, "").getCode()).isEqualTo("COACH_MODEL_NOT_FOUND");
        assertThat(GeminiCoachClient.httpError(429, "").getCode()).isEqualTo("COACH_RATE_LIMITED");
        assertThat(GeminiCoachClient.httpError(500, "").getCode()).isEqualTo("COACH_PROVIDER_ERROR");
    }

    @Test
    void blockedOrEmptyRepliesAreErrors() throws IOException {
        GeminiCoachClient blocked = clientReplying(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
        assertThatThrownBy(() -> blocked.complete("s", CONVERSATION)).extracting("code").isEqualTo("COACH_DECLINED");
        stop();

        GeminiCoachClient empty = clientReplying(200, reply("", "STOP"));
        assertThatThrownBy(() -> empty.complete("s", CONVERSATION)).extracting("code").isEqualTo("COACH_EMPTY");
    }

    @Test
    void missingKeyIsReportedWithoutCallingTheProvider() {
        GeminiCoachClient client = new GeminiCoachClient(
                new CoachProperties.Gemini("", "gemini-test", "http://127.0.0.1:1", 5, null), 4000);

        assertThat(client.configured()).isFalse();
        assertThatThrownBy(() -> client.complete("s", CONVERSATION)).extracting("code").isEqualTo("COACH_NOT_CONFIGURED");
    }

    @Test
    void providerSettingPicksTheClient() {
        CoachProperties.Gemini g = new CoachProperties.Gemini("k", "gemini-test", "http://x", 5, null);
        CoachModelConfig config = new CoachModelConfig();

        assertThat(config.coachModelClient(new CoachProperties("gemini", "", "claude", 100, 12, g)).provider())
                .isEqualTo("gemini");
        assertThat(config.coachModelClient(new CoachProperties(null, "", "claude", 100, 12, g)).provider())
                .isEqualTo("gemini");
        assertThat(config.coachModelClient(new CoachProperties("anthropic", "a", "claude", 100, 12, g)).provider())
                .isEqualTo("anthropic");
    }
}
