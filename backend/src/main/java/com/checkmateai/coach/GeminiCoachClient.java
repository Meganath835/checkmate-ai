package com.checkmateai.coach;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Google Gemini implementation of {@link CoachModelClient}, calling the generateContent REST
 * endpoint. Uses the same GEMINI_API_KEY as scoresheet scanning (free tier available).
 */
public class GeminiCoachClient implements CoachModelClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiCoachClient.class);
    private static final Pattern MODEL_NAME = Pattern.compile("[A-Za-z0-9._-]{1,80}");
    static long RETRY_DELAY_MS = 2000;

    private final CoachProperties.Gemini props;
    private final long maxTokens;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http;

    public GeminiCoachClient(CoachProperties.Gemini props, long maxTokens) {
        this.props = props;
        this.maxTokens = maxTokens;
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
    public Reply complete(String systemPrompt, List<Turn> conversation) {
        if (!configured()) {
            throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_NOT_CONFIGURED",
                    "The AI Coach is not configured. Set GEMINI_API_KEY on the backend.");
        }
        List<String> models = props.models();
        for (String m : models) {
            if (!MODEL_NAME.matcher(m).matches()) {
                throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_MODEL_INVALID",
                        "COACH_GEMINI_MODEL or COACH_GEMINI_FALLBACK_MODELS has an invalid model name.");
            }
        }
        // With no fallback configured, a busy model gets one more try after a short pause.
        List<String> attempts = models.size() == 1 ? List.of(models.get(0), models.get(0)) : models;
        String body = requestBody(systemPrompt, conversation);
        CoachException last = null;
        for (int i = 0; i < attempts.size(); i++) {
            String model = attempts.get(i);
            if (i > 0 && attempts.get(i).equals(attempts.get(i - 1))) {
                sleep(RETRY_DELAY_MS);
            }
            try {
                HttpResponse<String> response = send(model, body);
                if (response.statusCode() == 200) {
                    return new Reply(parseResponse(response.body()), model);
                }
                last = httpError(response.statusCode(), response.body());
                // Busy or over the free quota: another model has its own capacity and quota.
                if (response.statusCode() != 503 && response.statusCode() != 429) {
                    throw last;
                }
                log.info("Gemini model {} answered {}; {}", model, response.statusCode(),
                        i + 1 < attempts.size() ? "trying " + attempts.get(i + 1) : "giving up");
            } catch (HttpTimeoutException e) {
                last = new CoachException(HttpStatus.GATEWAY_TIMEOUT, "COACH_TIMEOUT",
                        "The coach took too long to answer. Please try again.");
                log.info("Gemini model {} timed out; {}", model,
                        i + 1 < attempts.size() ? "trying " + attempts.get(i + 1) : "giving up");
            } catch (IOException e) {
                throw new CoachException(HttpStatus.BAD_GATEWAY, "COACH_UNREACHABLE",
                        "Could not reach the AI provider. Check your network connection.");
            }
        }
        throw last;
    }

    private HttpResponse<String> send(String model, String body) throws IOException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.baseUrl() + "/models/" + model + ":generateContent"))
                .timeout(Duration.ofSeconds(props.timeoutSeconds()))
                .header("Content-Type", "application/json")
                // Header rather than ?key= so the key never appears in URLs or access logs.
                .header("x-goog-api-key", props.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_INTERRUPTED", "The request was interrupted.");
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_INTERRUPTED", "The request was interrupted.");
        }
    }

    String requestBody(String systemPrompt, List<Turn> conversation) {
        ObjectNode root = json.createObjectNode();
        root.putObject("systemInstruction").putArray("parts").addObject().put("text", systemPrompt);
        ArrayNode contents = root.putArray("contents");
        for (Turn t : conversation) {
            ObjectNode c = contents.addObject();
            c.put("role", t.role().equals("assistant") ? "model" : "user");
            c.putArray("parts").addObject().put("text", t.content());
        }
        root.putObject("generationConfig").put("maxOutputTokens", maxTokens);
        return json.writeValueAsString(root);
    }

    String parseResponse(String body) {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException e) {
            throw providerError("unreadable response");
        }
        if (!root.path("promptFeedback").path("blockReason").asString("").isEmpty()) {
            throw declined();
        }
        JsonNode candidate = root.path("candidates").path(0);
        if (candidate.isMissingNode()) {
            throw providerError("no candidates");
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) {
                text.append(part.path("text").asString(""));
            }
        }
        String finish = candidate.path("finishReason").asString("STOP");
        String answer = text.toString().trim();
        if (finish.equals("SAFETY") || finish.equals("PROHIBITED_CONTENT") || finish.equals("BLOCKLIST")) {
            throw declined();
        }
        if (answer.isEmpty()) {
            throw new CoachException(HttpStatus.BAD_GATEWAY, "COACH_EMPTY", "The coach returned an empty response.");
        }
        if (finish.equals("MAX_TOKENS")) {
            // Keep what was written, but say it was cut short rather than ending mid-sentence silently.
            answer += "\n\n_(The answer was cut short. Ask a narrower question for the rest.)_";
        }
        return answer;
    }

    static CoachException httpError(int status, String body) {
        String b = body == null ? "" : body;
        if (status == 401 || status == 403 || (status == 400 && (b.contains("API_KEY_INVALID") || b.contains("API key not valid")))) {
            return new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_AUTH_FAILED",
                    "The AI provider rejected the API key. Check GEMINI_API_KEY.");
        }
        if (status == 404) {
            return new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_MODEL_NOT_FOUND",
                    "The Gemini model was not found. Set COACH_GEMINI_MODEL to a current Gemini model.");
        }
        if (status == 503) {
            return new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_BUSY",
                    "The AI coach is busy right now (high demand). Please try again in a minute.");
        }
        if (status == 429) {
            return new CoachException(HttpStatus.TOO_MANY_REQUESTS, "COACH_RATE_LIMITED",
                    "The free usage limit was reached for now. Wait a minute and try again.");
        }
        log.warn("Gemini coach returned HTTP {}: {}", status, b.length() > 300 ? b.substring(0, 300) : b);
        return new CoachException(HttpStatus.BAD_GATEWAY, "COACH_PROVIDER_ERROR",
                "The AI provider returned an error (" + status + "). Please try again.");
    }

    private static CoachException declined() {
        return new CoachException(HttpStatus.UNPROCESSABLE_ENTITY, "COACH_DECLINED",
                "The coach declined to answer this request. Try rephrasing your question about the game.");
    }

    private static CoachException providerError(String why) {
        log.warn("Gemini coach reply problem: {}", why);
        return new CoachException(HttpStatus.BAD_GATEWAY, "COACH_PROVIDER_ERROR",
                "The AI provider returned an unexpected reply. Please try again.");
    }
}
