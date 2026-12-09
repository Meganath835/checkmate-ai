package com.checkmateai.coach;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;

@RestController
@RequestMapping("/api/coach")
public class CoachController {

    private final CoachService coach;
    private final CurrentPlayerProvider player;

    public CoachController(CoachService coach, CurrentPlayerProvider player) {
        this.coach = coach;
        this.player = player;
    }

    @GetMapping("/status")
    public CoachService.StatusDto status() {
        return coach.status();
    }

    @GetMapping("/conversations")
    public List<CoachService.ConversationSummary> list() {
        return coach.list(player.currentPlayerId());
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public CoachService.ConversationDto create(@RequestBody CoachService.CreateConversationRequest request) {
        return coach.create(player.currentPlayerId(), request);
    }

    @GetMapping("/conversations/{id}")
    public CoachService.ConversationDto get(@PathVariable long id) {
        return coach.get(player.currentPlayerId(), id);
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        coach.delete(player.currentPlayerId(), id);
    }

    @PostMapping("/conversations/{id}/messages")
    public CoachService.SendMessageResult send(@PathVariable long id,
                                               @RequestBody CoachService.SendMessageRequest request) {
        return coach.send(player.currentPlayerId(), id, request);
    }
}
