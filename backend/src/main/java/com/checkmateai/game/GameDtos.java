package com.checkmateai.game;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.Pattern;

public final class GameDtos {

    private GameDtos() {
    }

    public record ImportError(int gameIndex, String white, String black, String message) {
    }

    public record ImportResult(long importId, String fileName, int gamesFound, int imported, int duplicates,
                               int failed, int unresolvedSide, List<Long> importedGameIds,
                               List<ImportError> errors) {
    }

    public record ImportHistoryItem(long id, String fileName, int gamesFound, int imported, int duplicates,
                                    int failed, Instant createdAt) {
    }

    public record GameSummary(long id, String white, String black, Integer whiteElo, Integer blackElo,
                              String playerColor, String result, String outcome, LocalDate date, String rawDate,
                              String eco, String opening, String timeControl, int plyCount, boolean hasClockData,
                              String analysisStatus, Double playerAccuracy, Integer inaccuracies,
                              Integer mistakes, Integer blunders, Instant importedAt) {
    }

    public record GamePage(List<GameSummary> items, int page, int size, long total) {
    }

    public record MoveDto(int ply, String san, String uci, String fenBefore, String fenAfter, Long clockMs) {
    }

    public record GameDetail(GameSummary summary, String event, String site, String termination,
                             String openingSource, Integer baseTimeSeconds, Integer incrementSeconds,
                             String startFen, List<MoveDto> moves, String pgn) {
    }

    public record UpdateGameRequest(@Pattern(regexp = "WHITE|BLACK") String playerColor) {
    }
}
