package com.checkmateai.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The frontend normally proxies /api through Next.js, so CORS is only needed
 * when the UI calls the backend directly during local development.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:3100", "http://127.0.0.1:3100")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE");
    }
}
