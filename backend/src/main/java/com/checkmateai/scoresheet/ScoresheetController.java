package com.checkmateai.scoresheet;

import java.io.IOException;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.common.player.CurrentPlayerProvider;
import com.checkmateai.scoresheet.ScoresheetDtos.Draft;
import com.checkmateai.scoresheet.ScoresheetDtos.ScanStatus;
import com.checkmateai.scoresheet.ScoresheetDtos.ValidateRequest;

import jakarta.validation.Valid;

/**
 * Scoresheet scanning. Like every /api endpoint, these require a logged-in user
 * (when accounts are on). The photo is never stored.
 */
@RestController
@RequestMapping("/api/scoresheets")
public class ScoresheetController {

    private final ScoresheetService service;
    private final CurrentPlayerProvider player;

    public ScoresheetController(ScoresheetService service, CurrentPlayerProvider player) {
        this.service = service;
        this.player = player;
    }

    @GetMapping("/status")
    public ScanStatus status() {
        return service.status();
    }

    @PostMapping(value = "/read", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Draft read(@RequestPart("file") MultipartFile file) {
        try {
            return service.scan(player.currentPlayerId(), file.getBytes());
        } catch (IOException e) {
            throw ApiException.badRequest("UPLOAD_FAILED", "Could not read the uploaded photo");
        }
    }

    @PostMapping("/validate")
    public Draft validate(@Valid @RequestBody ValidateRequest request) {
        return service.validate(request.headers(), request.moves());
    }
}
