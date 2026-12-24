package com.checkmateai.scoresheet.template;

import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;

@RestController
@RequestMapping("/api/scoresheet-templates")
public class TemplateController {

    private final TemplateService templates;
    private final CurrentPlayerProvider player;

    public TemplateController(TemplateService templates, CurrentPlayerProvider player) {
        this.templates = templates;
        this.player = player;
    }

    @GetMapping
    public List<TemplateService.TemplateDto> list() {
        return templates.list(player.currentPlayerId());
    }

    /** Settings to start a new template from. */
    @GetMapping("/defaults")
    public TemplateConfig defaults() {
        return TemplateConfig.defaults();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TemplateService.TemplateDto create(@RequestBody TemplateService.SaveRequest request) {
        return templates.create(player.currentPlayerId(), request);
    }

    @GetMapping("/{id}")
    public TemplateService.TemplateDto get(@PathVariable long id) {
        return templates.get(player.currentPlayerId(), id);
    }

    @PutMapping("/{id}")
    public TemplateService.TemplateDto update(@PathVariable long id, @RequestBody TemplateService.SaveRequest request) {
        return templates.update(player.currentPlayerId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        templates.delete(player.currentPlayerId(), id);
    }

    /** PDF for unsaved settings: the designer's live preview and "download without saving". */
    @PostMapping("/pdf")
    public ResponseEntity<byte[]> pdf(@RequestBody(required = false) TemplateConfig config,
                                      @RequestParam(defaultValue = "false") boolean download) {
        player.currentPlayerId(); // logged-in users only, like every other endpoint
        return pdfResponse(templates.pdf(config), "scoresheet.pdf", download);
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> savedPdf(@PathVariable long id, @RequestParam(defaultValue = "true") boolean download) {
        long playerId = player.currentPlayerId();
        String name = templates.get(playerId, id).name().replaceAll("[^A-Za-z0-9 _-]", "").strip();
        return pdfResponse(templates.pdf(playerId, id), (name.isEmpty() ? "scoresheet" : name) + ".pdf", download);
    }

    private static ResponseEntity<byte[]> pdfResponse(byte[] pdf, String filename, boolean download) {
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(filename).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf);
    }
}
