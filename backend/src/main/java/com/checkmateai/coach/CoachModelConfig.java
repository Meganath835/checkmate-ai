package com.checkmateai.coach;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Picks the coach's model provider from COACH_PROVIDER: "gemini" (default) or "anthropic". */
@Configuration
class CoachModelConfig {

    @Bean
    CoachModelClient coachModelClient(CoachProperties props) {
        return props.useAnthropic()
                ? new AnthropicCoachClient(props)
                : new GeminiCoachClient(props.gemini(), props.maxTokens());
    }
}
