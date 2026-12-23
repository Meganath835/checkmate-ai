package com.checkmateai.scoresheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.scoresheet.ScoresheetReader.Sheet;
import com.sun.net.httpserver.HttpServer;

/** Talks to a fake OCR service on localhost: no Python or PaddleOCR needed. */
class PaddleScoresheetReaderTest {

    static final String SERVICE_JSON = """
            {"isScoresheet": true, "white": "", "black": "", "event": "", "date": "", "result": "",
             "rows": [{"number": 1, "white": "e4", "black": "es", "whiteUnclear": false, "blackUnclear": false},
                      {"number": 2, "white": "NF3", "black": "Nc6", "whiteUnclear": true, "blackUnclear": false}],
             "timingsMs": {"opencv": 170, "model_load": 0, "ocr": 2000}, "model": "en_PP-OCRv5_mobile_rec"}""";

    static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};

    HttpServer server;
    final AtomicReference<String> seenPath = new AtomicReference<>();
    final AtomicReference<String> seenType = new AtomicReference<>();
    final AtomicReference<String> seenToken = new AtomicReference<>();
    final AtomicInteger seenBytes = new AtomicInteger();
    final AtomicInteger calls = new AtomicInteger();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    PaddleScoresheetReader readerReplying(int status, String body, String token) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            seenPath.set(exchange.getRequestURI().toString());
            seenType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            seenToken.set(exchange.getRequestHeaders().getFirst("X-OCR-Token"));
            seenBytes.set(exchange.getRequestBody().readAllBytes().length);
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        // Trailing slash on purpose: it must not produce "//read".
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        return new PaddleScoresheetReader(new ScoresheetProperties.Paddle(url, token, 5));
    }

    @Test
    void sendsThePhotoAndReadsTheRows() throws IOException {
        PaddleScoresheetReader reader = readerReplying(200, SERVICE_JSON, "");

        Sheet sheet = reader.read(JPG, ImageType.JPEG);

        assertThat(seenPath.get()).isEqualTo("/read");
        assertThat(seenType.get()).isEqualTo("image/jpeg");
        assertThat(seenBytes.get()).isEqualTo(JPG.length);
        assertThat(seenToken.get()).isNull();
        assertThat(sheet.scoresheet()).isTrue();
        assertThat(sheet.rows()).hasSize(2);
        assertThat(sheet.rows().get(0).black()).isEqualTo("es");
        assertThat(sheet.rows().get(1).whiteUnclear()).isTrue();
        assertThat(sheet.white()).isEmpty();
    }

    @Test
    void sendsTheSharedTokenWhenSet() throws IOException {
        readerReplying(200, SERVICE_JSON, "s3cret").read(JPG, ImageType.JPEG);

        assertThat(seenToken.get()).isEqualTo("s3cret");
    }

    @Test
    void noTableFoundIsExplainedAsAPhotoProblem() throws IOException {
        PaddleScoresheetReader reader = readerReplying(422,
                "{\"code\": \"NO_TABLE\", \"message\": \"No scoresheet move table was found in this photo.\"}", "");

        assertThatThrownBy(() -> reader.read(JPG, ImageType.JPEG))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("four corners")
                .extracting("code").isEqualTo("NOT_A_SCORESHEET");
    }

    @Test
    void heicIsRejectedWithoutCallingTheService() throws IOException {
        PaddleScoresheetReader reader = readerReplying(200, SERVICE_JSON, "");

        assertThatThrownBy(() -> reader.read(JPG, ImageType.HEIC))
                .extracting("code").isEqualTo("UNSUPPORTED_IMAGE");
        assertThat(calls.get()).isZero();
    }

    @Test
    void serviceNotRunningIsReportedClearly() throws IOException {
        // Grab a free port, then close it so nothing is listening there.
        int port;
        try (var s = new java.net.ServerSocket(0)) {
            port = s.getLocalPort();
        }
        PaddleScoresheetReader reader = new PaddleScoresheetReader(
                new ScoresheetProperties.Paddle("http://127.0.0.1:" + port, "", 5));

        assertThatThrownBy(() -> reader.read(JPG, ImageType.JPEG))
                .hasMessageContaining("not running")
                .extracting("code").isEqualTo("SCAN_UNREACHABLE");
    }

    @Test
    void serviceErrorsMapToClearCodes() {
        assertThat(PaddleScoresheetReader.httpError(415, "").getCode()).isEqualTo("UNSUPPORTED_IMAGE");
        assertThat(PaddleScoresheetReader.httpError(413, "").getCode()).isEqualTo("FILE_TOO_LARGE");
        assertThat(PaddleScoresheetReader.httpError(401, "").getCode()).isEqualTo("SCAN_AUTH_FAILED");
        assertThat(PaddleScoresheetReader.httpError(500, "{\"code\":\"OCR_FAILED\"}").getCode())
                .isEqualTo("SCAN_PROVIDER_ERROR");
    }

    @Test
    void providerSettingPicksTheReader() {
        ScoresheetProperties.Paddle paddle = new ScoresheetProperties.Paddle("http://127.0.0.1:8090", "", 60);
        ScoresheetReaderConfig config = new ScoresheetReaderConfig();

        assertThat(config.scoresheetReader(new ScoresheetProperties("", "m", "u", 5, 10, 30, "paddle", paddle)).provider())
                .isEqualTo("paddle");
        assertThat(config.scoresheetReader(new ScoresheetProperties("", "m", "u", 5, 10, 30, null, paddle)).provider())
                .isEqualTo("paddle");
        assertThat(config.scoresheetReader(new ScoresheetProperties("k", "m", "u", 5, 10, 30, "gemini", paddle)).provider())
                .isEqualTo("gemini");
    }

    @Test
    void missingUrlIsNotConfigured() {
        PaddleScoresheetReader reader = new PaddleScoresheetReader(new ScoresheetProperties.Paddle("", "", 5));

        assertThat(reader.configured()).isFalse();
        assertThat(new PaddleScoresheetReader(null).configured()).isFalse();
    }
}
