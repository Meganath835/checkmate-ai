package com.checkmateai.analysis;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.game.Game;
import com.checkmateai.game.GameService;

/** Short transactions used by the job runner, so long engine work never holds a DB transaction open. */
@Component
class AnalysisPersistence {

    record JobInput(long jobId, long playerId, long gameId, int depth, List<GameAnalyzer.PlayedMove> moves) {
    }

    private final AnalysisJobRepository jobs;
    private final GameAnalysisRepository analyses;
    private final GameService games;

    AnalysisPersistence(AnalysisJobRepository jobs, GameAnalysisRepository analyses, GameService games) {
        this.jobs = jobs;
        this.analyses = analyses;
        this.games = games;
    }

    @Transactional
    public List<Long> requeueInterruptedAndListQueued() {
        jobs.findByStatusOrderByIdAsc(AnalysisJob.Status.RUNNING).forEach(AnalysisJob::requeue);
        return jobs.findByStatusOrderByIdAsc(AnalysisJob.Status.QUEUED).stream().map(AnalysisJob::getId).toList();
    }

    @Transactional
    public JobInput start(long jobId) {
        AnalysisJob job = jobs.findById(jobId).orElse(null);
        if (job == null || job.getStatus() != AnalysisJob.Status.QUEUED) {
            return null;
        }
        Game game = games.requireWithMoves(job.getPlayerId(), job.getGameId());
        List<GameAnalyzer.PlayedMove> moves = game.getMoves().stream()
                .map(m -> new GameAnalyzer.PlayedMove(m.getPly(), m.getUci(), m.getFenBefore(), m.getFenAfter()))
                .toList();
        job.start(moves.size() + 1);
        return new JobInput(job.getId(), job.getPlayerId(), job.getGameId(), job.getDepth(), moves);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void progress(long jobId, int done) {
        jobs.updateProgress(jobId, done);
    }

    /** Replaces any previous analysis of the game atomically. */
    @Transactional
    public void store(long gameId, String engineName, int depth, GameAnalyzer.GameResult result) {
        analyses.findByGameId(gameId).ifPresent(existing -> {
            analyses.delete(existing);
            analyses.flush();
        });
        GameAnalysis analysis = new GameAnalysis(gameId, engineName, depth, GameAnalyzer.MULTI_PV,
                result.whiteAccuracy(), result.blackAccuracy());
        for (GameAnalyzer.MoveResult r : result.moves()) {
            analysis.getEvaluations().add(new MoveEvaluation(analysis, r));
        }
        analyses.save(analysis);
    }

    @Transactional
    public void succeed(long jobId, String warning) {
        jobs.findById(jobId).ifPresent(j -> j.succeed(warning));
    }

    @Transactional
    public void fail(long jobId, String message) {
        jobs.findById(jobId).ifPresent(j -> j.fail(message.length() > 2000 ? message.substring(0, 2000) : message));
    }
}
