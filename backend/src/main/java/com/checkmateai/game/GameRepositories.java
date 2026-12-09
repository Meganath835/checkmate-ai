package com.checkmateai.game;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

final class GameRepositories {
    private GameRepositories() {
    }
}

interface GameRepository extends JpaRepository<Game, Long> {

    Optional<Game> findByIdAndPlayerId(Long id, Long playerId);

    boolean existsByPlayerIdAndDedupHash(Long playerId, String dedupHash);

    long countByPlayerId(Long playerId);

    @Query("select g from Game g left join fetch g.moves where g.id = :id and g.playerId = :playerId")
    Optional<Game> findWithMoves(Long id, Long playerId);

    List<Game> findByPlayerIdAndPlayerColorIsNull(Long playerId);

    @Query(value = "select g.id from game g where g.player_id = :playerId"
            + " and not exists (select 1 from game_analysis a where a.game_id = g.id) order by g.id", nativeQuery = true)
    List<Long> findUnanalyzedIds(Long playerId);
}

interface PgnImportRepository extends JpaRepository<PgnImport, Long> {

    List<PgnImport> findTop20ByPlayerIdOrderByCreatedAtDesc(Long playerId);
}
