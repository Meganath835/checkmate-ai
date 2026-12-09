package com.checkmateai.intelligence;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;

@RestController
@RequestMapping("/api/intelligence")
public class IntelligenceController {

    private final IntelligenceQueryService queries;
    private final CurrentPlayerProvider player;

    public IntelligenceController(IntelligenceQueryService queries, CurrentPlayerProvider player) {
        this.queries = queries;
        this.player = player;
    }

    @GetMapping
    public IntelligenceQueryService.ProfileDto profile() {
        return queries.profile(player.currentPlayerId());
    }

    @GetMapping("/patterns/{id}")
    public IntelligenceQueryService.PatternDetailDto pattern(@PathVariable long id) {
        return queries.pattern(player.currentPlayerId(), id);
    }
}
