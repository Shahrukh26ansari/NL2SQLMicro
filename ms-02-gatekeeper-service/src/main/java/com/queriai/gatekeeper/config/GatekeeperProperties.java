package com.queriai.gatekeeper.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Type-safe binding for the gatekeeper.* block in application.yml.
 *
 * @RefreshScope: Rate limits, complexity thresholds, and allowed
 * providers/databases can all be tuned live via Config Server + busrefresh
 * without pod restarts.
 */
@Data
@Component
@RefreshScope
@ConfigurationProperties(prefix = "gatekeeper")
public class GatekeeperProperties {

    private RateLimit  rateLimit  = new RateLimit();
    private Validation validation = new Validation();
    private Complexity complexity = new Complexity();
    private Kafka      kafka      = new Kafka();

    private List<String> allowedProviders = List.of(
            "AUTO", "OPENAI", "CLAUDE", "GEMINI", "OLLAMA");

    private List<String> allowedDatabases = List.of(
            "MYSQL", "POSTGRESQL", "MONGODB");

    @Data
    public static class RateLimit {
        private int capacity             = 60;
        private int refillTokens         = 60;
        private int refillPeriodMinutes  = 1;
    }

    @Data
    public static class Validation {
        private int minLength = 3;
        private int maxLength = 2000;
    }

    @Data
    public static class Complexity {
        /** Complexity score >= this value routes to CLOUD AI */
        private int cloudThreshold  = 7;
        /** Complexity score >= this value routes to HYBRID (try local, fallback cloud) */
        private int hybridThreshold = 4;
    }

    @Data
    public static class Kafka {
        private String topicAuditLogs    = "audit-logs";
        private String topicSystemErrors = "system-errors";
    }
}
