package com.checkmateai.game;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.events.DomainEvents;

/** Commands on stored games, plus a narrow read API used by other modules. */
@Service
public class GameService {

    private final GameRepository games;
    private final ApplicationEventPublisher events;

    GameService(GameRepository games, ApplicationEventPublisher events) {
        this.games = games;
        this.events = events;
    }

    @Transactional
    public void setPlayerColor(long playerId, long gameId, String color) {
        Game game = games.findByIdAndPlayerId(gameId, playerId).orElseThrow(() -> ApiException.notFound("Game"));
        game.setPlayerColor(color);
        events.publishEvent(new DomainEvents.GameChanged(playerId, gameId, false));
    }

    @Transactional
    public void delete(long playerId, long gameId) {
        Game game = games.findByIdAndPlayerId(gameId, playerId).orElseThrow(() -> ApiException.notFound("Game"));
        games.delete(game);
        events.publishEvent(new DomainEvents.GameChanged(playerId, gameId, true));
    }

    /** Loads a game with its moves, enforcing ownership. */
    @Transactional(readOnly = true)
    public Game requireWithMoves(long playerId, long gameId) {
        Game g = games.findWithMoves(gameId, playerId).orElseThrow(() -> ApiException.notFound("Game"));
        g.getMoves().size();
        return g;
    }

    @Transactional(readOnly = true)
    public Game require(long playerId, long gameId) {
        return games.findByIdAndPlayerId(gameId, playerId).orElseThrow(() -> ApiException.notFound("Game"));
    }

    @Transactional(readOnly = true)
    public List<Long> idsFor(long playerId, List<Long> requested) {
        return games.findAllById(requested).stream()
                .filter(g -> g.getPlayerId() == playerId)
                .map(Game::getId)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Long> unanalyzedGameIds(long playerId) {
        return games.findUnanalyzedIds(playerId);
    }

    @Transactional(readOnly = true)
    public long count(long playerId) {
        return games.countByPlayerId(playerId);
    }
}
