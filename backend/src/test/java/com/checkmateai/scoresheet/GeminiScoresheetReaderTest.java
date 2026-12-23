package com.checkmateai.scoresheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.scoresheet.ScoresheetReader.Sheet;
import com.sun.net.httpserver.HttpServer;

/** Talks to a fake Gemini endpoint on localhost: no real API calls, no key needed. */
class GeminiScoresheetReaderTest {

    static final String SHEET_JSON = """
            {"isScoresheet":true,"white":"Alice","black":"Bob","event":"Club night","date":"17/12/2026","result":"1-0",
             "rows":[{"number":1,"white":"e4","black":"e5","whiteUnclear":false,"blackUnclear":false},
                     {"number":2,"white":"Nf3","black":"Nc6","whiteUnclear":false,"blackUnclear":true}]}""";

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

    HttpServer server;
    final AtomicReference<String> seenKey = new AtomicReference<>();
    final AtomicReference<String> seenPath = new AtomicReference<>();
    final AtomicReference<String> seenBody = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    GeminiScoresheetReader readerReplying(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seenKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            seenPath.set(exchange.getRequestURI().toString());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
        return new GeminiScoresheetReader(new ScoresheetProperties("test-key", "gemini-test", base, 5, 10, 30, "gemini", null));
    }

    static String geminiReply(String text, String finishReason) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + escaped + "\"}]},\"finishReason\":\""
                + finishReason + "\"}]}";
    }

    @Test
    void sendsPhotoWithKeyInHeaderAndParsesTheSheet() throws Exception {
        GeminiScoresheetReader reader = readerReplying(200, geminiReply(SHEET_JSON, "STOP"));

        Sheet sheet = reader.read(PNG, ImageType.PNG);

        assertThat(seenPath.get()).isEqualTo("/v1beta/models/gemini-test:generateContent");
        assertThat(seenKey.get()).isEqualTo("test-key");
        assertThat(seenBody.get()).contains("\"mimeType\":\"image/png\"", "\"responseSchema\"", "application/json")
                .doesNotContain("test-key");
        assertThat(sheet.scoresheet()).isTrue();
        assertThat(sheet.white()).isEqualTo("Alice");
        assertThat(sheet.date()).isEqualTo("17/12/2026");
        assertThat(sheet.rows()).hasSize(2);
        assertThat(sheet.rows().get(1).black()).isEqualTo("Nc6");
        assertThat(sheet.rows().get(1).blackUnclear()).isTrue();
    }

    @Test
    void codeFencedJsonIsAccepted() throws Exception {
        GeminiScoresheetReader reader = readerReplying(200, geminiReply("```json\n" + SHEET_JSON + "\n```", "STOP"));

        assertThat(reader.read(PNG, ImageType.PNG).rows()).hasSize(2);
    }

    @Test
    void providerFailuresBecomeClearErrors() throws Exception {
        assertCode(readerReplying(400, "{\"error\":{\"message\":\"API key not valid. Please pass a valid API key.\"}}"),
                "SCAN_AUTH_FAILED");
        stop();
        assertCode(readerReplying(404, "{}"), "SCAN_MODEL_NOT_FOUND");
        stop();
        assertCode(readerReplying(429, "{}"), "SCAN_RATE_LIMITED");
        stop();
        assertCode(readerReplying(500, "{}"), "SCAN_PROVIDER_ERROR");
        stop();
        GeminiScoresheetReader.RETRY_DELAY_MS = 0;
        assertCode(readerReplying(503, "{}"), "SCAN_BUSY");
        stop();
        assertCode(readerReplying(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}"), "SCAN_DECLINED");
        stop();
        assertCode(readerReplying(200, geminiReply("{\"rows\":[", "MAX_TOKENS")), "SCAN_INCOMPLETE");
        stop();
        assertCode(readerReplying(200, geminiReply("not json", "STOP")), "SCAN_PROVIDER_ERROR");
    }

    @Test
    void withoutAKeyNothingIsSent() {
        GeminiScoresheetReader reader = new GeminiScoresheetReader(
                new ScoresheetProperties("", "gemini-test", "http://127.0.0.1:9", 5, 10, 30, "gemini", null));

        assertThat(reader.configured()).isFalse();
        assertThatThrownBy(() -> reader.read(PNG, ImageType.PNG))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("SCAN_NOT_CONFIGURED");
    }

    static void assertCode(GeminiScoresheetReader reader, String code) {
        assertThatThrownBy(() -> reader.read(PNG, ImageType.PNG))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo(code);
    }
}
