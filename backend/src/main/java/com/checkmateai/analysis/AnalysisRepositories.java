package com.checkmateai.analysis;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

final class AnalysisRepositories {
    private AnalysisRepositories() {
    }
}

interface AnalysisJobRepository extends JpaRepository<AnalysisJob, Long> {

    List<AnalysisJob> findByStatusOrderByIdAsc(AnalysisJob.Status status);

    boolean existsByGameIdAndStatusIn(Long gameId, Collection<AnalysisJob.Status> statuses);

    List<AnalysisJob> findTop50ByPlayerIdOrderByIdDesc(Long playerId);

    List<AnalysisJob> findByPlayerIdAndStatusInOrderByIdAsc(Long playerId, Collection<AnalysisJob.Status> statuses);

    @Modifying
    @Query("update AnalysisJob j set j.progressDone = :done where j.id = :id")
    void updateProgress(Long id, int done);
}

interface GameAnalysisRepository extends JpaRepository<GameAnalysis, Long> {

    Optional<GameAnalysis> findByGameId(Long gameId);

    @Query("select a from GameAnalysis a left join fetch a.evaluations where a.gameId = :gameId")
    Optional<GameAnalysis> findWithEvaluations(Long gameId);

    boolean existsByGameId(Long gameId);
}
