package com.checkmateai.training;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

final class TrainingRepositories {
    private TrainingRepositories() {
    }
}

interface PuzzleRepository extends JpaRepository<Puzzle, Long> {

    List<Puzzle> findByPlayerIdOrderByCreatedAtDesc(Long playerId);

    Optional<Puzzle> findByIdAndPlayerId(Long id, Long playerId);

    boolean existsByPlayerIdAndGameIdAndPly(Long playerId, Long gameId, int ply);

    @Modifying
    @Query("delete from Puzzle p where p.gameId = :gameId")
    void deleteByGameId(Long gameId);
}

interface PuzzleAttemptRepository extends JpaRepository<PuzzleAttempt, Long> {

    List<PuzzleAttempt> findByPlayerIdOrderByAttemptedAtAsc(Long playerId);

    List<PuzzleAttempt> findByPuzzleIdOrderByAttemptedAtAsc(Long puzzleId);
}
