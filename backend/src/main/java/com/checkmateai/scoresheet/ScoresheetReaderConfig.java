package com.checkmateai.scoresheet;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Picks the scoresheet reader from SCORESHEET_PROVIDER: "paddle" (default, local) or "gemini". */
@Configuration
class ScoresheetReaderConfig {

    @Bean
    ScoresheetReader scoresheetReader(ScoresheetProperties props) {
        return props.useGemini() ? new GeminiScoresheetReader(props) : new PaddleScoresheetReader(props.paddle());
    }
}
