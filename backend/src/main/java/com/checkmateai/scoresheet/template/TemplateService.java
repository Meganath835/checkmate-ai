package com.checkmateai.scoresheet.template;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.common.error.ApiException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class TemplateService {

    public static final int MAX_TEMPLATES = 30;
    public static final int MAX_NAME = 60;

    public record TemplateDto(long id, String name, TemplateConfig config, Instant createdAt, Instant updatedAt) {
    }

    public record SaveRequest(String name, TemplateConfig config) {
    }

    private final ScoresheetTemplateRepository repo;
    private final JsonMapper json = JsonMapper.builder().build();

    public TemplateService(ScoresheetTemplateRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<TemplateDto> list(long playerId) {
        return repo.findByPlayerIdOrderByUpdatedAtDesc(playerId).stream().map(this::dto).toList();
    }

    @Transactional(readOnly = true)
    public TemplateDto get(long playerId, long id) {
        return dto(find(playerId, id));
    }

    @Transactional
    public TemplateDto create(long playerId, SaveRequest request) {
        if (repo.countByPlayerId(playerId) >= MAX_TEMPLATES) {
            throw ApiException.conflict("TOO_MANY_TEMPLATES",
                    "You can keep up to " + MAX_TEMPLATES + " templates. Delete one you no longer use.");
        }
        Checked c = check(request);
        return dto(repo.save(new ScoresheetTemplate(playerId, c.name, c.configJson)));
    }

    @Transactional
    public TemplateDto update(long playerId, long id, SaveRequest request) {
        ScoresheetTemplate t = find(playerId, id);
        Checked c = check(request);
        t.update(c.name, c.configJson);
        return dto(t);
    }

    @Transactional
    public void delete(long playerId, long id) {
        repo.delete(find(playerId, id));
    }

    /** The printable PDF for any settings (used for the live preview and for downloads). */
    public byte[] pdf(TemplateConfig config) {
        return TemplatePdf.render(TemplateLayout.of(config == null ? TemplateConfig.defaults() : config));
    }

    @Transactional(readOnly = true)
    public byte[] pdf(long playerId, long id) {
        return pdf(get(playerId, id).config());
    }

    private record Checked(String name, String configJson) {
    }

    private Checked check(SaveRequest request) {
        if (request == null) {
            throw ApiException.badRequest("INVALID_TEMPLATE", "Send a name and the template settings.");
        }
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw ApiException.badRequest("INVALID_TEMPLATE", "Give the template a name of 1 to " + MAX_NAME + " characters.");
        }
        TemplateConfig config = (request.config() == null ? TemplateConfig.defaults() : request.config()).normalized();
        TemplateLayout.of(config); // must fit on the page before it can be saved
        return new Checked(name, json.writeValueAsString(config));
    }

    private ScoresheetTemplate find(long playerId, long id) {
        return repo.findByIdAndPlayerId(id, playerId).orElseThrow(() -> ApiException.notFound("Template"));
    }

    private TemplateDto dto(ScoresheetTemplate t) {
        TemplateConfig config;
        try {
            config = json.readValue(t.getConfig(), TemplateConfig.class).normalized();
        } catch (JacksonException e) {
            config = TemplateConfig.defaults();
        }
        return new TemplateDto(t.getId(), t.getName(), config, t.getCreatedAt(), t.getUpdatedAt());
    }
}
