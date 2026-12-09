package com.checkmateai.engine;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/engine")
public class EngineController {

    private final ChessEngine engine;

    public EngineController(ChessEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/status")
    public ChessEngine.EngineStatus status() {
        return engine.status();
    }
}
