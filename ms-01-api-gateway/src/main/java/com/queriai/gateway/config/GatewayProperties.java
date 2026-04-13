package com.queriai.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Type-safe binding for the app.* block in application.yml.
 * Injected via @ConfigurationProperties — no @Value scattered across code.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class GatewayProperties {

    private Jwt jwt = new Jwt();
    private RateLimit rateLimit = new RateLimit();

    @Data
    public static class Jwt {
        /** HMAC-SHA256 signing secret. Min 32 chars. Inject via K8s Secret. */
        private String secret;
        /** Paths that bypass JWT validation (login, health, etc.) */
        private List<String> publicPaths = List.of();
    }

    @Data
    public static class RateLimit {
        /** Bucket capacity (burst) */
        private int capacity = 60;
        /** Tokens refilled per period */
        private int refillTokens = 60;
        /** Refill period in minutes */
        private int refillPeriodMinutes = 1;
    }
}
