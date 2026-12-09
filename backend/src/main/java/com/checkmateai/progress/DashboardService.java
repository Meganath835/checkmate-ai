package com.checkmateai.progress;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.analysis.AnalysisJobService;
import com.checkmateai.coach.CoachService;
import com.checkmateai.engine.ChessEngine;
import com.checkmateai.game.GameDtos.GameSummary;
import com.checkmateai.game.GameQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService.PatternDto;
import com.checkmateai.profile.ProfileDtos.ProfileDto;
import com.checkmateai.profile.ProfileService;
import com.checkmateai.training.TrainingService;

/** Aggregates the dashboard overview from the other modules' read APIs. No values are computed here. */
@Service
public class DashboardService {

    public record Counts(int gamesImported, int gamesAnalyzed, int gamesPendingAnalysis, int gamesNeedingSide,
                         int activeJobs) {
    }

    public record TrainingSnapshot(int totalPuzzles, int dueCount, Double solveRate, int totalAttempts,
                                   Long nextPuzzleId, List<TrainingService.Recommendation> recommendations) {
    }

    public record DashboardDto(ProfileDto profile, Counts counts, List<GameSummary> recentGames,
                               List<PatternDto> topWeaknesses, int establishedWeaknesses, int emergingSignals, Double avgAccuracy,
                               TrainingSnapshot training, List<ProgressService.GameBucket> trend,
                               ChessEngine.EngineStatus engine, CoachService.StatusDto coach) {
    }

    private final ProfileService profiles;
    private final GameQueryService games;
    private final IntelligenceQueryService intelligence;
    private final TrainingService training;
    private final ProgressService progress;
    private final AnalysisJobService jobs;
    private final ChessEngine engine;
    private final CoachService coach;

    DashboardService(ProfileService profiles, GameQueryService games, IntelligenceQueryService intelligence,
                     TrainingService training, ProgressService progress, AnalysisJobService jobs,
                     ChessEngine engine, CoachService coach) {
        this.profiles = profiles;
        this.games = games;
        this.intelligence = intelligence;
        this.training = training;
        this.progress = progress;
        this.jobs = jobs;
        this.engine = engine;
        this.coach = coach;
    }

    @Transactional(readOnly = true)
    public DashboardDto dashboard(long playerId) {
        IntelligenceQueryService.ProfileDto intel = intelligence.profile(playerId);
        long pending = games.list(playerId, GameQueryService.Filter.NOT_ANALYZED, null, 0, 1).total();
        long analyzedAll = games.list(playerId, GameQueryService.Filter.ANALYZED, null, 0, 1).total();
        int active = jobs.jobs(playerId, true).size();
        List<GameSummary> recent = games.list(playerId, GameQueryService.Filter.ANALYZED, null, 0, 5).items();
        TrainingService.Overview t = training.overview(playerId);
        return new DashboardDto(
                profiles.getProfile(playerId),
                new Counts(intel.gamesImported(), (int) analyzedAll, (int) pending, intel.gamesNeedingSide(), active),
                recent,
                intel.established().stream().limit(3).toList(),
                intel.established().size(),
                intel.emerging().size(),
                intel.avgAccuracy(),
                new TrainingSnapshot(t.totalPuzzles(), t.dueCount(), t.solveRate(), t.totalAttempts(), t.nextPuzzleId(),
                        t.recommendations().stream().limit(3).toList()),
                progress.gameTrend(playerId),
                engine.status(),
                coach.status());
    }
}
