package com.checkmateai.analysis;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api")
public class AnalysisController {

    public record EnqueueRequest(@NotEmpty @Size(max = 500) List<Long> gameIds, boolean force) {
    }

    private final AnalysisJobService jobs;
    private final AnalysisQueryService queries;
    private final CurrentPlayerProvider player;

    public AnalysisController(AnalysisJobService jobs, AnalysisQueryService queries, CurrentPlayerProvider player) {
        this.jobs = jobs;
        this.queries = queries;
        this.player = player;
    }

    @PostMapping("/analysis/jobs")
    public AnalysisJobService.EnqueueResult enqueue(@Valid @RequestBody EnqueueRequest request) {
        return jobs.enqueue(player.currentPlayerId(), request.gameIds(), request.force());
    }

    @PostMapping("/analysis/jobs/pending")
    public AnalysisJobService.EnqueueResult enqueuePending() {
        return jobs.enqueuePending(player.currentPlayerId());
    }

    @GetMapping("/analysis/jobs")
    public List<AnalysisJobService.JobDto> list(@RequestParam(defaultValue = "false") boolean active) {
        return jobs.jobs(player.currentPlayerId(), active);
    }

    @GetMapping("/games/{id}/analysis")
    public AnalysisQueryService.AnalysisDto analysis(@PathVariable long id) {
        return queries.analysis(player.currentPlayerId(), id);
    }
}
