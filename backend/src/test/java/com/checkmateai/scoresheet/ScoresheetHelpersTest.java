package com.checkmateai.scoresheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.scoresheet.MoveCorrector.ReadPly;
import com.checkmateai.scoresheet.ScoresheetDtos.Headers;
import com.checkmateai.scoresheet.ScoresheetReader.Row;

class ScoresheetHelpersTest {

    @Test
    void imageTypeComesFromTheBytesNotTheName() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        byte[] webp = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        byte[] heic = "\0\0\0\u0018ftypheic\0\0\0\0".getBytes(StandardCharsets.ISO_8859_1);

        assertThat(ImageType.sniff(jpeg)).contains(ImageType.JPEG);
        assertThat(ImageType.sniff(png)).contains(ImageType.PNG);
        assertThat(ImageType.sniff(webp)).contains(ImageType.WEBP);
        assertThat(ImageType.sniff(heic)).contains(ImageType.HEIC);
        assertThat(ImageType.sniff("[Event \"x\"] 1. e4".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(ImageType.sniff(new byte[3])).isEmpty();
    }

    @Test
    void rowsBecomeHalfMovesInOrderIgnoringRepeats() {
        List<ReadPly> plies = ScoresheetService.toPlies(List.of(
                new Row(2, "Nf3", "Nc6", false, true),
                new Row(1, "e4", "e5", false, false),
                new Row(2, "Nh3", "", false, false)));

        assertThat(plies).extracting(ReadPly::text).containsExactly("e4", "e5", "Nf3", "Nc6");
        assertThat(plies.get(3).unclear()).isTrue();
    }

    @Test
    void headersAreNormalisedForPgn() {
        assertThat(ScoresheetService.pgnDate("17/12/2026")).isEqualTo("2026.12.17");
        assertThat(ScoresheetService.pgnDate("12/17/2026")).isEqualTo("2026.12.17");
        assertThat(ScoresheetService.pgnDate("2026-1-5")).isEqualTo("2026.01.05");
        assertThat(ScoresheetService.pgnDate("last Tuesday")).isEmpty();
        assertThat(ScoresheetService.pgnResult("½-½")).isEqualTo("1/2-1/2");
        assertThat(ScoresheetService.pgnResult("1 - 0")).isEqualTo("1-0");
        assertThat(ScoresheetService.pgnResult("won")).isEmpty();
        assertThat(ScoresheetService.tag("Bob \"the\" \\ [Rook]")).isEqualTo("Bob the  Rook");
    }

    @Test
    void pgnUsesPlaceholdersForMissingHeaders() {
        String pgn = ScoresheetService.pgn(new Headers("Alice", "", "", "2026.12.17", ""), "1. e4 e5");

        assertThat(pgn).contains("[White \"Alice\"]", "[Black \"?\"]", "[Event \"Scoresheet scan\"]",
                "[Date \"2026.12.17\"]", "[Result \"*\"]").endsWith("1. e4 e5 *\n");
    }

    @Test
    void scanLimiterCapsScansPerHourPerPlayer() {
        MutableClock clock = new MutableClock();
        ScanLimiter limiter = new ScanLimiter(new ScoresheetProperties("k", "m", "u", 5, 10, 2, "gemini", null), clock);

        limiter.acquire(1);
        limiter.acquire(1);
        limiter.acquire(2); // other players are unaffected
        assertThatThrownBy(() -> limiter.acquire(1))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("limit of 2 scans per hour")
                .hasMessageContaining("60 minutes");

        clock.now = clock.now.plus(Duration.ofMinutes(61));
        limiter.acquire(1);
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
