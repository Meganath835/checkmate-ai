package com.checkmateai.game;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.player.CurrentPlayerProvider;
import com.checkmateai.game.GameDtos.GameDetail;
import com.checkmateai.game.GameDtos.GamePage;
import com.checkmateai.game.GameDtos.GameSummary;
import com.checkmateai.game.GameDtos.ImportHistoryItem;
import com.checkmateai.game.GameDtos.ImportResult;
import com.checkmateai.game.GameDtos.UpdateGameRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
public class GameController {

    /** The servlet allows 10 MB uploads for scoresheet photos; PGN files keep their 5 MB limit. */
    private static final long MAX_PGN_BYTES = 5L * 1024 * 1024;

    private final GameImportService importService;
    private final GameQueryService queries;
    private final GameService gameService;
    private final CurrentPlayerProvider player;

    public GameController(GameImportService importService, GameQueryService queries, GameService gameService,
                          CurrentPlayerProvider player) {
        this.importService = importService;
        this.queries = queries;
        this.gameService = gameService;
        this.player = player;
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportResult importPgn(@RequestPart("file") MultipartFile file,
                                  @RequestParam(value = "username", required = false) String username) {
        if (file.getSize() > MAX_PGN_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "PGN files are limited to 5 MB");
        }
        if (username != null && username.length() > 80) {
            throw ApiException.badRequest("VALIDATION_FAILED", "username must be at most 80 characters");
        }
        try {
            return importService.importPgn(player.currentPlayerId(), file.getOriginalFilename(), file.getBytes(), username);
        } catch (IOException e) {
            throw ApiException.badRequest("UPLOAD_FAILED", "Could not read the uploaded file");
        }
    }

    @GetMapping("/imports")
    public List<ImportHistoryItem> importHistory() {
        return importService.history(player.currentPlayerId());
    }

    @GetMapping("/games")
    public GamePage list(@RequestParam(defaultValue = "ALL") GameQueryService.Filter filter,
                         @RequestParam(required = false) String q,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size) {
        return queries.list(player.currentPlayerId(), filter, q, page, size);
    }

    @GetMapping("/games/{id}")
    public GameDetail detail(@PathVariable long id) {
        return queries.detail(player.currentPlayerId(), id);
    }

    @PatchMapping("/games/{id}")
    public GameSummary update(@PathVariable long id, @Valid @RequestBody UpdateGameRequest request) {
        long playerId = player.currentPlayerId();
        gameService.setPlayerColor(playerId, id, request.playerColor());
        return queries.summary(playerId, id);
    }

    @DeleteMapping("/games/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        gameService.delete(player.currentPlayerId(), id);
    }
}
