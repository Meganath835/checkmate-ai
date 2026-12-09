package com.checkmateai.coach;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

final class CoachRepositories {
    private CoachRepositories() {
    }
}

interface CoachConversationRepository extends JpaRepository<CoachConversation, Long> {

    List<CoachConversation> findTop50ByPlayerIdOrderByUpdatedAtDesc(Long playerId);

    Optional<CoachConversation> findByIdAndPlayerId(Long id, Long playerId);
}

interface CoachMessageRepository extends JpaRepository<CoachMessage, Long> {

    List<CoachMessage> findByConversationIdOrderByIdAsc(Long conversationId);

    long countByConversationId(Long conversationId);
}
