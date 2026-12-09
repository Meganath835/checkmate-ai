package com.checkmateai.intelligence;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

final class IntelligenceRepositories {
    private IntelligenceRepositories() {
    }
}

interface MoveFeatureRepository extends JpaRepository<MoveFeature, Long> {

    @Modifying
    @Query("delete from MoveFeature f where f.gameId = :gameId")
    void deleteByGameId(Long gameId);

    List<MoveFeature> findByGameIdOrderByPly(Long gameId);
}

interface WeaknessPatternRepository extends JpaRepository<WeaknessPattern, Long> {

    List<WeaknessPattern> findByPlayerId(Long playerId);

    Optional<WeaknessPattern> findByIdAndPlayerId(Long id, Long playerId);

    Optional<WeaknessPattern> findByPlayerIdAndCode(Long playerId, String code);
}

interface WeaknessEvidenceRepository extends JpaRepository<WeaknessEvidence, Long> {

    @Modifying
    @Query("delete from WeaknessEvidence e where e.patternId = :patternId")
    void deleteByPatternId(Long patternId);

}

interface WeaknessSnapshotRepository extends JpaRepository<WeaknessSnapshot, Long> {

    List<WeaknessSnapshot> findByPlayerIdAndPatternCodeOrderByComputedAtAsc(Long playerId, String patternCode);

    List<WeaknessSnapshot> findByPlayerIdOrderByComputedAtAsc(Long playerId);
}
