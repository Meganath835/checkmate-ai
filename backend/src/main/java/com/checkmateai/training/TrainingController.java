package com.checkmateai.training;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.player.CurrentPlayerProvider;

@RestController
@RequestMapping("/api/training")
public class TrainingController {

    public record RevealRequest(Long timeMs) {
    }

    private final TrainingService training;
    private final CurrentPlayerProvider player;

    public TrainingController(TrainingService training, CurrentPlayerProvider player) {
        this.training = training;
        this.player = player;
    }

    @GetMapping("/overview")
    public TrainingService.Overview overview() {
        return training.overview(player.currentPlayerId());
    }

    @GetMapping("/puzzles")
    public List<TrainingService.PuzzleSummary> deck(@RequestParam(required = false) String pattern,
                                                    @RequestParam(required = false) String theme) {
        if (theme != null && !theme.equals("TACTICAL") && !theme.equals("POSITIONAL")) {
            throw ApiException.badRequest("VALIDATION_FAILED", "theme must be TACTICAL or POSITIONAL");
        }
        return training.deck(player.currentPlayerId(), pattern, theme);
    }

    @GetMapping("/puzzles/{id}")
    public TrainingService.PuzzleDto puzzle(@PathVariable long id) {
        return training.puzzle(player.currentPlayerId(), id);
    }

    @PostMapping("/puzzles/{id}/check")
    public TrainingService.CheckResult check(@PathVariable long id, @RequestBody TrainingService.CheckRequest request) {
        if (request.moves() != null && (request.moves().size() > 10
                || request.moves().stream().anyMatch(m -> m == null || !m.matches("[a-h][1-8][a-h][1-8][nbrq]?")))) {
            throw ApiException.badRequest("INVALID_MOVES", "Moves must be UCI strings such as e2e4");
        }
        return training.check(player.currentPlayerId(), id, request);
    }

    @PostMapping("/puzzles/{id}/reveal")
    public TrainingService.CheckResult reveal(@PathVariable long id, @RequestBody(required = false) RevealRequest request) {
        return training.reveal(player.currentPlayerId(), id, request == null ? null : request.timeMs());
    }
}
