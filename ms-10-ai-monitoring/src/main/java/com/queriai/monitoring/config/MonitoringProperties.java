package com.queriai.monitoring.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * Type-safe config binding for the monitoring.* block.
 *
 * The costPer1kTokens map is annotated @RefreshScope via the
 * CostCalculator bean — updating prices in Config Server + busrefresh
 * immediately reflects in cost estimates without pod restart.
 */
@Data
@Component
@ConfigurationProperties(prefix = "monitoring")
public class MonitoringProperties {

    /**
     * Cost in USD per 1000 tokens, keyed by provider name (uppercase).
     * Defaults are set here as fallback when not in application.yml.
     */
    private Map<String, BigDecimal> costPer1kTokens = new HashMap<>(Map.of(
            "OPENAI",  new BigDecimal("0.005"),
            "CLAUDE",  new BigDecimal("0.003"),
            "GEMINI",  new BigDecimal("0.00125"),
            "OLLAMA",  BigDecimal.ZERO,
            "AUTO",    new BigDecimal("0.003")
    ));

    private Kafka kafka        = new Kafka();
    private int   retentionDays = 180;

    @Data
    public static class Kafka {
        private Topics topics = new Topics();

        @Data
        public static class Topics {
            private String aiRequests       = "ai-requests";
            private String aiResponses      = "ai-responses";
            private String mcpQueryExecuted = "mcp-query-executed";
        }
    }
}
