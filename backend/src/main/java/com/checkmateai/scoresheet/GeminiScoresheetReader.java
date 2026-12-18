package com.checkmateai.scoresheet;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.checkmateai.common.error.ApiException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Google Gemini implementation of {@link ScoresheetReader}, calling the
 * generateContent REST endpoint with the photo inline and a JSON response schema.
 * The photo is sent once and not stored by this application.
 */
@Component
public class GeminiScoresheetReader implements ScoresheetReader {

    private static final Logger log = LoggerFactory.getLogger(GeminiScoresheetReader.class);
    private static final Pattern MODEL_NAME = Pattern.compile("[A-Za-z0-9._-]{1,80}");
    private static final int MAX_ROWS = 300;
    static long RETRY_DELAY_MS = 2000;

    static final String PROMPT = """
            This image should be a photo of a handwritten chess scoresheet.
            Transcribe it exactly as written. Do not correct, complete or invent moves: if a move looks \
            wrong or illegal, still write what is on the sheet. Another program checks the moves against \
            the rules of chess afterwards.

            Rules:
            - One entry in "rows" per numbered row on the sheet, in order, with the White move and the Black move.
            - Write moves in English algebraic notation (K Q R B N for pieces, files a-h, ranks 1-8). \
            If the sheet uses another language's piece letters or figurines, convert only the piece letter.
            - Write castling as O-O or O-O-O. Keep "x", "+", "#" and "=" if they are written.
            - If a cell is blank, use an empty string. Stop after the last row that has a move.
            - Set whiteUnclear / blackUnclear to true when you are not confident you read that move correctly.
            - Fill white, black, event, date and result from the sheet's header if they are written, \
            otherwise use an empty string. result is one of 1-0, 0-1, 1/2-1/2 or an empty string.
            - If the image is not a chess scoresheet, set isScoresheet to false and return no rows.
            """;

    private final ScoresheetProperties props;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http;

    public GeminiScoresheetReader(ScoresheetProperties props) {
        this.props = props;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public boolean configured() {
        return props.configured();
    }

    @Override
    public String provider() {
        return "gemini";
    }

    @Override
    public String model() {
        return props.model();
    }

    @Override
    public Sheet read(byte[] image, ImageType type) {
        if (!configured()) {
            throw notConfigured();
        }
        if (!MODEL_NAME.matcher(props.model()).matches()) {
            throw ApiException.unavailable("SCAN_MODEL_INVALID", "GEMINI_MODEL is not a valid model name.");
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.baseUrl() + "/models/" + props.model() + ":generateContent"))
                .timeout(Duration.ofSeconds(props.timeoutSeconds()))
                .header("Content-Type", "application/json")
                // Header rather than ?key= so the key never appears in URLs or access logs.
                .header("x-goog-api-key", props.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(image, type), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // "Model overloaded" answers come back within seconds: one quiet retry usually succeeds.
            if (response.statusCode() == 503) {
                log.info("Gemini busy (503); retrying once");
                Thread.sleep(RETRY_DELAY_MS);
                response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            }
        } catch (HttpTimeoutException e) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "SCAN_TIMEOUT",
                    "Reading the scoresheet took too long. Please try again.");
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_UNREACHABLE",
                    "Could not reach the scoresheet reader (Gemini). Check your network connection.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SCAN_INTERRUPTED", "The scan was interrupted.");
        }
        if (response.statusCode() != 200) {
            throw httpError(response.statusCode(), response.body());
        }
        return parseResponse(response.body());
    }

    String requestBody(byte[] image, ImageType type) {
        ObjectNode root = json.createObjectNode();
        ObjectNode content = root.putArray("contents").addObject();
        content.put("role", "user");
        ArrayNode parts = content.putArray("parts");
        ObjectNode inline = parts.addObject().putObject("inlineData");
        inline.put("mimeType", type.mimeType());
        inline.put("data", Base64.getEncoder().encodeToString(image));
        parts.addObject().put("text", PROMPT);

        ObjectNode config = root.putObject("generationConfig");
        config.put("responseMimeType", "application/json");
        config.put("maxOutputTokens", 16384);
        config.set("responseSchema", schema());
        return json.writeValueAsString(root);
    }

    private ObjectNode schema() {
        ObjectNode row = json.createObjectNode().put("type", "OBJECT");
        ObjectNode rowProps = row.putObject("properties");
        rowProps.putObject("number").put("type", "INTEGER");
        rowProps.putObject("white").put("type", "STRING");
        rowProps.putObject("black").put("type", "STRING");
        rowProps.putObject("whiteUnclear").put("type", "BOOLEAN");
        rowProps.putObject("blackUnclear").put("type", "BOOLEAN");
        row.putArray("required").add("number").add("white").add("black").add("whiteUnclear").add("blackUnclear");

        ObjectNode schema = json.createObjectNode().put("type", "OBJECT");
        ObjectNode p = schema.putObject("properties");
        p.putObject("isScoresheet").put("type", "BOOLEAN");
        for (String field : List.of("white", "black", "event", "date", "result")) {
            p.putObject(field).put("type", "STRING");
        }
        ObjectNode rows = p.putObject("rows").put("type", "ARRAY");
        rows.set("items", row);
        schema.putArray("required").add("isScoresheet").add("rows");
        return schema;
    }

    Sheet parseResponse(String body) {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException e) {
            throw providerError("unreadable response");
        }
        String blocked = root.path("promptFeedback").path("blockReason").asString("");
        if (!blocked.isEmpty()) {
            throw declined();
        }
        JsonNode candidate = root.path("candidates").path(0);
        if (candidate.isMissingNode()) {
            throw providerError("no candidates");
        }
        String finish = candidate.path("finishReason").asString("STOP");
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) {
                text.append(part.path("text").asString(""));
            }
        }
        if (finish.equals("MAX_TOKENS")) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SCAN_INCOMPLETE",
                    "The scoresheet reader stopped before finishing this sheet. Try a photo of one game only.");
        }
        if (!finish.equals("STOP") || text.isEmpty()) {
            throw declined();
        }
        return parseSheet(text.toString());
    }

    Sheet parseSheet(String text) {
        String s = text.strip();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        JsonNode node;
        try {
            node = json.readTree(s);
        } catch (JacksonException e) {
            throw providerError("reply was not JSON");
        }
        List<Row> rows = new ArrayList<>();
        for (JsonNode r : node.path("rows")) {
            if (rows.size() >= MAX_ROWS) {
                break;
            }
            rows.add(new Row(r.path("number").asInt(rows.size() + 1),
                    r.path("white").asString("").strip(), r.path("black").asString("").strip(),
                    r.path("whiteUnclear").asBoolean(false), r.path("blackUnclear").asBoolean(false)));
        }
        return new Sheet(node.path("isScoresheet").asBoolean(!rows.isEmpty()),
                header(node, "white"), header(node, "black"), header(node, "event"),
                header(node, "date"), header(node, "result"), rows);
    }

    private static String header(JsonNode node, String field) {
        String v = node.path(field).asString("").strip();
        return v.length() > 100 ? v.substring(0, 100) : v;
    }

    static ApiException httpError(int status, String body) {
        String b = body == null ? "" : body;
        if (status == 401 || status == 403 || (status == 400 && (b.contains("API_KEY_INVALID") || b.contains("API key not valid")))) {
            return ApiException.unavailable("SCAN_AUTH_FAILED", "Gemini rejected the API key. Check GEMINI_API_KEY.");
        }
        if (status == 404) {
            return ApiException.unavailable("SCAN_MODEL_NOT_FOUND",
                    "The Gemini model was not found. Set GEMINI_MODEL to a current Gemini model.");
        }
        if (status == 503) {
            return ApiException.unavailable("SCAN_BUSY",
                    "Gemini is busy right now (high demand). Please try again in a minute.");
        }
        if (status == 429) {
            return ApiException.tooManyRequests("SCAN_RATE_LIMITED",
                    "Gemini's usage limit was reached. Wait a minute and try again.");
        }
        log.warn("Gemini returned HTTP {}: {}", status, b.length() > 300 ? b.substring(0, 300) : b);
        return new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_PROVIDER_ERROR",
                "The scoresheet reader returned an error (" + status + "). Please try again.");
    }

    private static ApiException notConfigured() {
        return ApiException.unavailable("SCAN_NOT_CONFIGURED",
                "Scoresheet scanning is not configured. Set GEMINI_API_KEY on the backend.");
    }

    private static ApiException declined() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SCAN_DECLINED",
                "The scoresheet reader could not process this image. Try another photo.");
    }

    private static ApiException providerError(String why) {
        log.warn("Gemini scoresheet reply problem: {}", why);
        return new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_PROVIDER_ERROR",
                "The scoresheet reader returned an unexpected reply. Please try again.");
    }
}
