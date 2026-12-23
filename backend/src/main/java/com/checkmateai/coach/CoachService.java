package com.checkmateai.coach;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.game.GameService;
import com.checkmateai.profile.ProfileDtos.SettingsDto;
import com.checkmateai.profile.ProfileService;

@Service
public class CoachService {

    public record StatusDto(boolean configured, String model, String provider) {
    }

    public record ConversationSummary(long id, String title, Long gameId, Instant updatedAt, long messageCount) {
    }

    public record MessageDto(long id, String role, String content, Integer focusPly, String model, Instant createdAt) {
    }

    public record ConversationDto(long id, String title, Long gameId, Instant createdAt, List<MessageDto> messages) {
    }

    public record CreateConversationRequest(Long gameId, String title) {
    }

    public record SendMessageRequest(String content, Integer focusPly) {
    }

    public record SendMessageResult(MessageDto userMessage, MessageDto reply) {
    }

    private final CoachConversationRepository conversations;
    private final CoachMessageRepository messages;
    private final CoachModelClient model;
    private final CoachContextBuilder contextBuilder;
    private final CoachProperties props;
    private final ProfileService profiles;
    private final GameService games;
    private final TransactionTemplate tx;

    CoachService(CoachConversationRepository conversations, CoachMessageRepository messages, CoachModelClient model,
                 CoachContextBuilder contextBuilder, CoachProperties props, ProfileService profiles,
                 GameService games, TransactionTemplate tx) {
        this.conversations = conversations;
        this.messages = messages;
        this.model = model;
        this.contextBuilder = contextBuilder;
        this.props = props;
        this.profiles = profiles;
        this.games = games;
        this.tx = tx;
    }

    public StatusDto status() {
        return new StatusDto(model.configured(), model.configured() ? model.model() : null, model.provider());
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(long playerId) {
        return conversations.findTop50ByPlayerIdOrderByUpdatedAtDesc(playerId).stream()
                .map(c -> new ConversationSummary(c.getId(), c.getTitle(), c.getGameId(), c.getUpdatedAt(),
                        messages.countByConversationId(c.getId())))
                .toList();
    }

    @Transactional
    public ConversationDto create(long playerId, CreateConversationRequest request) {
        Long gameId = request.gameId();
        String title = request.title();
        if (gameId != null) {
            var g = games.require(playerId, gameId);
            if (title == null || title.isBlank()) {
                title = "Game: " + nz(g.getWhiteName()) + " vs " + nz(g.getBlackName());
            }
        }
        if (title == null || title.isBlank()) {
            title = "General coaching";
        }
        CoachConversation c = conversations.save(new CoachConversation(playerId, gameId, truncate(title, 200)));
        return toDto(c);
    }

    @Transactional(readOnly = true)
    public ConversationDto get(long playerId, long conversationId) {
        return toDto(load(playerId, conversationId));
    }

    @Transactional
    public void delete(long playerId, long conversationId) {
        conversations.delete(load(playerId, conversationId));
    }

    /**
     * Sends a question to the coach. The LLM call happens outside any database
     * transaction; both messages are stored only if a reply was produced, so a
     * failed call never leaves a fake or half-finished exchange.
     */
    public SendMessageResult send(long playerId, long conversationId, SendMessageRequest request) {
        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty() || content.length() > 4000) {
            throw ApiException.badRequest("VALIDATION_FAILED", "Message must be between 1 and 4000 characters");
        }
        CoachConversation conversation = tx.execute(s -> load(playerId, conversationId));
        List<CoachModelClient.Turn> turns = new ArrayList<>();
        List<CoachMessage> history = tx.execute(s -> messages.findByConversationIdOrderByIdAsc(conversationId));
        int from = Math.max(0, history.size() - props.historyMessages());
        for (CoachMessage m : history.subList(from, history.size())) {
            turns.add(new CoachModelClient.Turn(m.getRole(), m.getContent()));
        }
        if (!turns.isEmpty() && turns.get(0).role().equals("assistant")) {
            turns.remove(0); // conversations sent to the model must start with the user
        }
        String question = content;
        if (request.focusPly() != null) {
            int moveNo = (request.focusPly() + 1) / 2;
            question = "[About move " + moveNo + (request.focusPly() % 2 == 1 ? " (White)" : " (Black)") + "] " + content;
        }
        turns.add(new CoachModelClient.Turn("user", question));

        SettingsDto settings = profiles.getSettings(playerId);
        String context = tx.execute(s -> contextBuilder.build(playerId, conversation.getGameId(), request.focusPly()));
        String system = CoachPrompts.system(settings.explanationLevel(), settings.coachVerbosity(), context);
        CoachModelClient.Reply reply = model.complete(system, turns);

        return tx.execute(s -> {
            CoachConversation c = load(playerId, conversationId);
            CoachMessage user = messages.save(new CoachMessage(c.getId(), "user", content, request.focusPly(), null));
            CoachMessage assistant = messages.save(new CoachMessage(c.getId(), "assistant", reply.text(),
                    request.focusPly(), reply.model()));
            if (history.isEmpty() && c.getGameId() == null) {
                c.setTitle(truncate(content, 80));
            }
            c.touch();
            return new SendMessageResult(toDto(user), toDto(assistant));
        });
    }

    private CoachConversation load(long playerId, long id) {
        return conversations.findByIdAndPlayerId(id, playerId).orElseThrow(() -> ApiException.notFound("Conversation"));
    }

    private ConversationDto toDto(CoachConversation c) {
        List<MessageDto> list = messages.findByConversationIdOrderByIdAsc(c.getId()).stream().map(CoachService::toDto).toList();
        return new ConversationDto(c.getId(), c.getTitle(), c.getGameId(), c.getCreatedAt(), list);
    }

    private static MessageDto toDto(CoachMessage m) {
        return new MessageDto(m.getId(), m.getRole(), m.getContent(), m.getFocusPly(), m.getModel(), m.getCreatedAt());
    }

    private static String nz(String v) {
        return v == null ? "?" : v;
    }

    private static String truncate(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max - 1) + "…";
    }
}
