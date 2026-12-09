package com.checkmateai.progress;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;

@RestController
@RequestMapping("/api")
public class ProgressController {

    private final ProgressService progress;
    private final DashboardService dashboard;
    private final CurrentPlayerProvider player;

    public ProgressController(ProgressService progress, DashboardService dashboard, CurrentPlayerProvider player) {
        this.progress = progress;
        this.dashboard = dashboard;
        this.player = player;
    }

    @GetMapping("/progress")
    public ProgressService.ProgressDto progress() {
        return progress.progress(player.currentPlayerId());
    }

    @GetMapping("/dashboard")
    public DashboardService.DashboardDto dashboard() {
        return dashboard.dashboard(player.currentPlayerId());
    }
}
