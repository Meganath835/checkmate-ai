package com.checkmateai.engine;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "checkmate.engine")
public record EngineProperties(String path, int threads, int hashMb, int multiPv, int poolSize, long positionTimeoutMs) {

    public EngineProperties {
        threads = threads <= 0 ? 1 : threads;
        hashMb = hashMb <= 0 ? 64 : hashMb;
        multiPv = multiPv <= 0 ? 2 : multiPv;
        poolSize = poolSize <= 0 ? 1 : poolSize;
        positionTimeoutMs = positionTimeoutMs <= 0 ? 30_000 : positionTimeoutMs;
    }
}
