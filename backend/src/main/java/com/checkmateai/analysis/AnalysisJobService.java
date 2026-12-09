package com.checkmateai.analysis;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.events.DomainEvents;
import com.checkmateai.engine.ChessEngine;
import com.checkmateai.game.GameService;
import com.checkmateai.profile.ProfileService;

@Service
public class AnalysisJobService {

    public record JobDto(long id, long gameId, String status, int depth, int progressDone, int progressTotal,
                         String error, java.time.Instant createdAt, java.time.Instant finishedAt) {
    }

    public record EnqueueResult(int queued, int skipped, List<Long> jobIds) {
    }

    private static final EnumSet<AnalysisJob.Status> ACTIVE = EnumSet.of(AnalysisJob.Status.QUEUED, AnalysisJob.Status.RUNNING);

    private final AnalysisJobRepository jobs;
    private final GameAnalysisRepository analyses;
    private final GameService games;
    private final ProfileService profiles;
    private final AnalysisProperties props;
    private final AnalysisJobRunner runner;
    private final ChessEngine engine;

    AnalysisJobService(AnalysisJobRepository jobs, GameAnalysisRepository analyses, GameService games,
                       ProfileService profiles, AnalysisProperties props, AnalysisJobRunner runner,
                       ChessEngine engine) {
        this.jobs = jobs;
        this.analyses = analyses;
        this.games = games;
        this.profiles = profiles;
        this.props = props;
        this.runner = runner;
        this.engine = engine;
    }

    /**
     * Queues analysis for the given games. Games already queued/running are
     * skipped; games already analysed are skipped unless {@code force} is set.
     */
    @Transactional
    public EnqueueResult enqueue(long playerId, List<Long> gameIds, boolean force) {
        ChessEngine.EngineStatus status = engine.status();
        if (!status.available()) {
            throw ApiException.unavailable("ENGINE_UNAVAILABLE", status.message());
        }
        int depth = props.clampDepth(profiles.getSettings(playerId).analysisDepth());
        List<Long> owned = games.idsFor(playerId, gameIds);
        if (owned.size() != gameIds.size()) {
            throw ApiException.notFound("One or more games");
        }
        List<Long> created = new ArrayList<>();
        int skipped = 0;
        for (Long gameId : owned) {
            if (jobs.existsByGameIdAndStatusIn(gameId, ACTIVE) || (!force && analyses.existsByGameId(gameId))) {
                skipped++;
                continue;
            }
            created.add(jobs.save(new AnalysisJob(playerId, gameId, depth)).getId());
        }
        submitAfterCommit(created);
        return new EnqueueResult(created.size(), skipped, created);
    }

    /** Queues every game of the player that has no analysis yet. */
    @Transactional
    public EnqueueResult enqueuePending(long playerId) {
        List<Long> pending = analysesPendingFor(playerId);
        if (pending.isEmpty()) {
            return new EnqueueResult(0, 0, List.of());
        }
        return enqueue(playerId, pending, false);
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onGamesImported(DomainEvents.GamesImported event) {
        if (!profiles.getSettings(event.playerId()).autoAnalyze() || !engine.status().available()) {
            return;
        }
        enqueue(event.playerId(), event.gameIds(), false);
    }

    @Transactional(readOnly = true)
    public List<JobDto> jobs(long playerId, boolean activeOnly) {
        List<AnalysisJob> list = activeOnly
                ? jobs.findByPlayerIdAndStatusInOrderByIdAsc(playerId, ACTIVE)
                : jobs.findTop50ByPlayerIdOrderByIdDesc(playerId);
        return list.stream().map(AnalysisJobService::toDto).toList();
    }

    private List<Long> analysesPendingFor(long playerId) {
        return games.unanalyzedGameIds(playerId);
    }

    private void submitAfterCommit(List<Long> jobIds) {
        if (jobIds.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    jobIds.forEach(runner::submit);
                }
            });
        } else {
            jobIds.forEach(runner::submit);
        }
    }

    static JobDto toDto(AnalysisJob j) {
        return new JobDto(j.getId(), j.getGameId(), j.getStatus().name(), j.getDepth(), j.getProgressDone(),
                j.getProgressTotal(), j.getError(), j.getCreatedAt(), j.getFinishedAt());
    }
}
