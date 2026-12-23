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
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import com.checkmateai.common.error.ApiException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads scoresheets with the local OCR service (ocr-service/service.py: OpenCV finds the move
 * table, PaddleOCR reads each cell). Free, runs on this machine, and the photo never leaves it.
 * Like every reader it only transcribes; {@link MoveCorrector} applies the rules of chess.
 */
public class PaddleScoresheetReader implements ScoresheetReader {

    private static final Logger log = LoggerFactory.getLogger(PaddleScoresheetReader.class);
    private static final int MAX_ROWS = 300;

    private final ScoresheetProperties.Paddle props;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http;

    public PaddleScoresheetReader(ScoresheetProperties.Paddle props) {
        this.props = props;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public boolean configured() {
        return props != null && props.configured();
    }

    @Override
    public String provider() {
        return "paddle";
    }

    @Override
    public String model() {
        return "PaddleOCR";
    }

    @Override
    public String setupHint() {
        return "Set OCR_SERVICE_URL on the backend and start the OCR service (see ocr-service/README.md).";
    }

    @Override
    public Sheet read(byte[] image, ImageType type) {
        if (!configured()) {
            throw ApiException.unavailable("SCAN_NOT_CONFIGURED", "Scoresheet scanning is not configured. " + setupHint());
        }
        if (type == ImageType.HEIC) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_IMAGE",
                    "HEIC photos can't be read here. Upload a JPG or PNG (on iPhone: Settings → Camera → Formats → "
                            + "Most Compatible, or send a screenshot of the photo).");
        }
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(props.url().replaceAll("/+$", "") + "/read"))
                .timeout(Duration.ofSeconds(props.timeoutSeconds()))
                .header("Content-Type", type.mimeType())
                .POST(HttpRequest.BodyPublishers.ofByteArray(image));
        if (props.token() != null && !props.token().isBlank()) {
            request.header("X-OCR-Token", props.token());
        }
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "SCAN_TIMEOUT",
                    "Reading the scoresheet took too long. Please try again.");
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_UNREACHABLE",
                    "The scoresheet reader (local OCR service) is not running. Start it and try again.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SCAN_INTERRUPTED", "The scan was interrupted.");
        }
        if (response.statusCode() != 200) {
            throw httpError(response.statusCode(), response.body());
        }
        return parseSheet(response.body());
    }

    Sheet parseSheet(String body) {
        JsonNode node;
        try {
            node = json.readTree(body);
        } catch (JacksonException e) {
            log.warn("OCR service reply was not JSON");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_PROVIDER_ERROR",
                    "The scoresheet reader returned an unexpected reply. Please try again.");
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
        if (status == 422 && b.contains("NO_TABLE")) {
            return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_A_SCORESHEET",
                    "The scoresheet's move table wasn't found. Photograph the whole sheet from straight above, "
                            + "flat, in good light, with all four corners visible.");
        }
        if (status == 415) {
            return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_IMAGE",
                    "This photo could not be opened. Upload a JPG or PNG.");
        }
        if (status == 413) {
            return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "The photo is too large.");
        }
        if (status == 401) {
            return ApiException.unavailable("SCAN_AUTH_FAILED",
                    "The OCR service rejected the backend. Check that OCR_SERVICE_TOKEN matches on both.");
        }
        log.warn("OCR service returned HTTP {}: {}", status, b.length() > 300 ? b.substring(0, 300) : b);
        return new ApiException(HttpStatus.BAD_GATEWAY, "SCAN_PROVIDER_ERROR",
                "The scoresheet reader returned an error (" + status + "). Please try again.");
    }
}
