package com.checkmateai.scoresheet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.scoresheet.MoveCorrector.ReadPly;
import com.checkmateai.scoresheet.ScoresheetDtos.Counts;
import com.checkmateai.scoresheet.ScoresheetDtos.Draft;
import com.checkmateai.scoresheet.ScoresheetDtos.Headers;
import com.checkmateai.scoresheet.ScoresheetDtos.ScanStatus;
import com.checkmateai.scoresheet.ScoresheetReader.Row;
import com.checkmateai.scoresheet.ScoresheetReader.Sheet;

/**
 * Photo -> reader -> chess-rule correction -> draft game for the review screen.
 * Nothing is saved here: the confirmed PGN goes through the normal import.
 */
@Service
public class ScoresheetService {

    private static final Pattern YMD = Pattern.compile("(\\d{4})[./-](\\d{1,2})[./-](\\d{1,2})");
    private static final Pattern DMY = Pattern.compile("(\\d{1,2})[./-](\\d{1,2})[./-](\\d{4})");

    private final ScoresheetReader reader;
    private final ScoresheetProperties props;
    private final ScanLimiter limiter;

    public ScoresheetService(ScoresheetReader reader, ScoresheetProperties props, ScanLimiter limiter) {
        this.reader = reader;
        this.props = props;
        this.limiter = limiter;
    }

    public ScanStatus status() {
        return new ScanStatus(reader.configured(), reader.provider(), reader.model(), props.maxImageMb());
    }

    public Draft scan(long playerId, byte[] image) {
        if (image == null || image.length == 0) {
            throw ApiException.badRequest("EMPTY_FILE", "The uploaded photo is empty.");
        }
        if (image.length > props.maxImageBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                    "The photo is larger than " + props.maxImageMb() + " MB.");
        }
        ImageType type = ImageType.sniff(image).orElseThrow(() -> new ApiException(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_IMAGE", "Upload a JPG, PNG, WEBP or HEIC photo."));
        if (!reader.configured()) {
            throw ApiException.unavailable("SCAN_NOT_CONFIGURED",
                    "Scoresheet scanning is not configured. Set GEMINI_API_KEY on the backend.");
        }
        limiter.acquire(playerId);

        Sheet sheet = reader.read(image, type);
        List<ReadPly> plies = toPlies(sheet.rows());
        if (!sheet.scoresheet() || plies.stream().allMatch(p -> p.text().isBlank())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_A_SCORESHEET",
                    "No chess moves could be found in this photo. Make sure the whole scoresheet is visible and in focus.");
        }
        Headers headers = new Headers(sheet.white(), sheet.black(), sheet.event(), sheet.date(), sheet.result());
        return draft(headers, MoveCorrector.correct(plies));
    }

    public Draft validate(Headers headers, List<ScoresheetDtos.MoveInput> moves) {
        List<ReadPly> plies = moves.stream().map(m -> new ReadPly(nullToEmpty(m.text()), Boolean.TRUE.equals(m.unclear()))).toList();
        return draft(headers == null ? new Headers("", "", "", "", "") : headers, MoveCorrector.correct(plies));
    }

    /** Rows in sheet order, flattened to half-moves. A repeated row number is ignored. */
    static List<ReadPly> toPlies(List<Row> rows) {
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingInt(Row::number));
        Set<Integer> seen = new HashSet<>();
        List<ReadPly> plies = new ArrayList<>();
        for (Row r : sorted) {
            if (!seen.add(r.number())) {
                continue;
            }
            plies.add(new ReadPly(nullToEmpty(r.white()), r.whiteUnclear()));
            plies.add(new ReadPly(nullToEmpty(r.black()), r.blackUnclear()));
        }
        return plies;
    }

    private Draft draft(Headers raw, MoveCorrector.Result result) {
        Headers h = new Headers(tag(raw.white()), tag(raw.black()), tag(raw.event()),
                pgnDate(raw.date()), pgnResult(raw.result()));
        Counts counts = new Counts(result.ok(), result.corrected(), result.unclear(), result.unchecked());
        return new Draft(h, result.moves(), counts, result.complete(), pgn(h, result.movetext()),
                reader.provider(), reader.model());
    }

    static String pgn(Headers h, String movetext) {
        String result = h.result().isEmpty() ? "*" : h.result();
        StringBuilder sb = new StringBuilder();
        sb.append("[Event \"").append(h.event().isEmpty() ? "Scoresheet scan" : h.event()).append("\"]\n");
        sb.append("[Site \"?\"]\n");
        sb.append("[Date \"").append(h.date().isEmpty() ? "????.??.??" : h.date()).append("\"]\n");
        sb.append("[White \"").append(h.white().isEmpty() ? "?" : h.white()).append("\"]\n");
        sb.append("[Black \"").append(h.black().isEmpty() ? "?" : h.black()).append("\"]\n");
        sb.append("[Result \"").append(result).append("\"]\n\n");
        sb.append(movetext.isEmpty() ? "" : movetext + " ").append(result).append('\n');
        return sb.toString();
    }

    /** PGN tag values may not contain quotes, backslashes or control characters. */
    static String tag(String v) {
        if (v == null) {
            return "";
        }
        String s = v.replaceAll("[\"\\\\\\p{Cntrl}\\[\\]]", "").strip();
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    /** Accepts 2026-12-17, 2026.12.17, 17/12/2026, 17.12.2026 (day first unless that is impossible). */
    static String pgnDate(String v) {
        if (v == null || v.isBlank()) {
            return "";
        }
        String s = v.strip();
        Matcher m = YMD.matcher(s);
        if (m.find()) {
            return date(m.group(1), m.group(2), m.group(3));
        }
        m = DMY.matcher(s);
        if (m.find()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            return b > 12 && a <= 12 ? date(m.group(3), m.group(1), m.group(2)) : date(m.group(3), m.group(2), m.group(1));
        }
        return "";
    }

    private static String date(String y, String mo, String d) {
        int month = Integer.parseInt(mo);
        int day = Integer.parseInt(d);
        if (month < 1 || month > 12 || day < 1 || day > 31) {
            return "";
        }
        return "%s.%02d.%02d".formatted(y, month, day);
    }

    static String pgnResult(String v) {
        if (v == null) {
            return "";
        }
        String s = v.replace(" ", "").replace("½", "1/2").replace("0.5", "1/2").replace('–', '-');
        return switch (s) {
            case "1-0" -> "1-0";
            case "0-1" -> "0-1";
            case "1/2-1/2", "1/2" , "=" -> "1/2-1/2";
            default -> "";
        };
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
