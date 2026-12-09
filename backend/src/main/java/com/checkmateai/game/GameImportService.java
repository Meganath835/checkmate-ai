package com.checkmateai.game;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.events.DomainEvents;
import com.checkmateai.game.GameDtos.ImportError;
import com.checkmateai.game.GameDtos.ImportHistoryItem;
import com.checkmateai.game.GameDtos.ImportResult;
import com.checkmateai.game.opening.OpeningBook;
import com.checkmateai.game.pgn.GameReplayer;
import com.checkmateai.game.pgn.GameReplayer.ReplayedMove;
import com.checkmateai.game.pgn.PgnGame;
import com.checkmateai.game.pgn.PgnParser;
import com.checkmateai.profile.ProfileService;

@Service
public class GameImportService {

    private static final int MAX_REPORTED_ERRORS = 25;

    private final GameRepository games;
    private final PgnImportRepository imports;
    private final ProfileService profiles;
    private final OpeningBook openingBook;
    private final ApplicationEventPublisher events;
    private final int maxGamesPerFile;

    GameImportService(GameRepository games, PgnImportRepository imports, ProfileService profiles,
                      OpeningBook openingBook, ApplicationEventPublisher events,
                      @Value("${checkmate.import.max-games-per-file:500}") int maxGamesPerFile) {
        this.games = games;
        this.imports = imports;
        this.profiles = profiles;
        this.openingBook = openingBook;
        this.events = events;
        this.maxGamesPerFile = maxGamesPerFile;
    }

    @Transactional
    public ImportResult importPgn(long playerId, String fileName, byte[] content, String username) {
        String safeName = validateFile(fileName, content);
        String text = decode(content);

        if (username != null && !username.isBlank()) {
            profiles.addUsernameIfAbsent(playerId, username);
        }
        List<String> usernames = profiles.usernames(playerId);

        List<PgnGame> parsed = PgnParser.parse(text);
        if (parsed.isEmpty()) {
            throw ApiException.badRequest("NO_GAMES_FOUND", "No PGN games were found in the file");
        }
        if (parsed.size() > maxGamesPerFile) {
            throw ApiException.badRequest("TOO_MANY_GAMES",
                    "File contains " + parsed.size() + " games; the limit is " + maxGamesPerFile + " per upload");
        }

        PgnImport record = imports.save(new PgnImport(playerId, GameMetadata.truncate(safeName, 255)));
        List<Long> importedIds = new ArrayList<>();
        List<ImportError> errors = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();
        int duplicates = 0;
        int failed = 0;
        int unresolved = 0;

        for (int index = 0; index < parsed.size(); index++) {
            PgnGame pg = parsed.get(index);
            List<ReplayedMove> moves;
            try {
                moves = GameReplayer.replay(pg);
            } catch (IllegalArgumentException e) {
                failed++;
                if (errors.size() < MAX_REPORTED_ERRORS) {
                    errors.add(new ImportError(index + 1, pg.header("White"), pg.header("Black"), e.getMessage()));
                }
                continue;
            }
            String hash = GameMetadata.dedupHash(pg.header("White"), pg.header("Black"), pg.header("Date"),
                    pg.result(), moves);
            if (!seenInFile.add(hash) || games.existsByPlayerIdAndDedupHash(playerId, hash)) {
                duplicates++;
                continue;
            }
            Game game = buildGame(playerId, record.getId(), pg, moves, hash, usernames);
            if (game.getPlayerColor() == null) {
                unresolved++;
            }
            importedIds.add(games.save(game).getId());
        }

        String summary = errors.stream()
                .map(e -> "#" + e.gameIndex() + ": " + e.message())
                .collect(Collectors.joining("\n"));
        record.record(parsed.size(), importedIds.size(), duplicates, failed, summary.isEmpty() ? null : summary);

        if (!importedIds.isEmpty()) {
            events.publishEvent(new DomainEvents.GamesImported(playerId, List.copyOf(importedIds)));
        }
        return new ImportResult(record.getId(), record.getFileName(), parsed.size(), importedIds.size(), duplicates,
                failed, unresolved, importedIds, errors);
    }

    @Transactional(readOnly = true)
    public List<ImportHistoryItem> history(long playerId) {
        return imports.findTop20ByPlayerIdOrderByCreatedAtDesc(playerId).stream()
                .map(i -> new ImportHistoryItem(i.getId(), i.getFileName(), i.getGamesFound(), i.getGamesImported(),
                        i.getDuplicates(), i.getFailed(), i.getCreatedAt()))
                .toList();
    }

    private Game buildGame(long playerId, Long importId, PgnGame pg, List<ReplayedMove> moves, String hash,
                           List<String> usernames) {
        Game g = new Game(playerId);
        g.setImportId(importId);
        g.setWhiteName(GameMetadata.truncate(pg.header("White"), 120));
        g.setBlackName(GameMetadata.truncate(pg.header("Black"), 120));
        g.setWhiteElo(GameMetadata.parseElo(pg.header("WhiteElo")));
        g.setBlackElo(GameMetadata.parseElo(pg.header("BlackElo")));
        g.setPlayerColor(GameMetadata.resolveColor(pg.header("White"), pg.header("Black"), usernames));
        g.setResult(pg.result());
        String rawDate = pg.header("Date") != null ? pg.header("Date") : pg.header("UTCDate");
        g.setRawDate(GameMetadata.truncate(rawDate, 20));
        g.setGameDate(GameMetadata.parseDate(rawDate));
        g.setEvent(GameMetadata.truncate(pg.header("Event"), 200));
        g.setSite(GameMetadata.truncate(pg.header("Site"), 200));
        g.setTimeControl(GameMetadata.truncate(pg.header("TimeControl"), 40));
        int[] tc = GameMetadata.parseTimeControl(pg.header("TimeControl"));
        if (tc != null) {
            g.setBaseTimeSeconds(tc[0]);
            g.setIncrementSeconds(tc[1]);
        }
        g.setTermination(GameMetadata.truncate(pg.header("Termination"), 120));
        applyOpening(g, pg, moves);
        g.setPlyCount(moves.size());
        long clocks = moves.stream().filter(m -> m.clockMs() != null).count();
        // Clock analysis is only trusted when (nearly) every move carries a clock value.
        g.setHasClockData(clocks >= Math.max(1, moves.size() - 1));
        g.setPgn(rebuildPgn(pg));
        g.setDedupHash(hash);
        for (ReplayedMove m : moves) {
            g.getMoves().add(new GameMove(g, m.ply(), m.san(), m.uci(), m.fenBefore(), m.fenAfter(),
                    g.isHasClockData() ? m.clockMs() : null));
        }
        return g;
    }

    private void applyOpening(Game g, PgnGame pg, List<ReplayedMove> moves) {
        String eco = pg.header("ECO");
        String name = pg.header("Opening");
        boolean standardStart = moves.get(0).fenBefore().equals(GameReplayer.START_FEN);
        if (name != null) {
            g.setEco(eco != null && eco.length() <= 3 ? eco : null);
            g.setOpeningName(GameMetadata.truncate(name, 200));
            g.setOpeningSource("PGN");
            return;
        }
        if (!standardStart) {
            return;
        }
        openingBook.identify(moves.stream().map(ReplayedMove::fenAfter).toList()).ifPresent(o -> {
            g.setEco(o.eco());
            g.setOpeningName(GameMetadata.truncate(o.name(), 200));
            g.setOpeningSource("INFERRED");
        });
        if (g.getOpeningName() == null && eco != null && eco.length() <= 3) {
            g.setEco(eco);
            g.setOpeningSource("PGN");
        }
    }

    /** Stores a clean, re-serialised copy of the game (headers + main line) rather than the raw upload. */
    private static String rebuildPgn(PgnGame pg) {
        StringBuilder sb = new StringBuilder();
        pg.headers().forEach((k, v) -> sb.append('[').append(k).append(" \"")
                .append(v.replace("\\", "\\\\").replace("\"", "\\\"")).append("\"]\n"));
        sb.append('\n');
        int ply = 0;
        for (PgnGame.PgnMove m : pg.moves()) {
            if (ply % 2 == 0) {
                sb.append(ply / 2 + 1).append(". ");
            }
            sb.append(m.san()).append(' ');
            ply++;
        }
        sb.append(pg.result()).append('\n');
        return sb.toString();
    }

    private static String validateFile(String fileName, byte[] content) {
        if (content == null || content.length == 0) {
            throw ApiException.badRequest("EMPTY_FILE", "The uploaded file is empty");
        }
        String name = fileName == null ? "upload.pgn" : fileName.replaceAll("[\\\\/]", "_");
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".pgn") && !lower.endsWith(".txt")) {
            throw ApiException.badRequest("INVALID_FILE_TYPE", "Only .pgn (or plain-text .txt) files are accepted");
        }
        for (byte b : content) {
            if (b == 0) {
                throw ApiException.badRequest("INVALID_FILE_CONTENT", "The file is not a text PGN file");
            }
        }
        return name;
    }

    private static String decode(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            return new String(content, StandardCharsets.ISO_8859_1);
        }
    }
}
