package com.queriai.aiagent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

/**
 * Type-safe binding for ai-agent.* in application.yml.
 * @RefreshScope — timeout and fallback provider can be updated live.
 */
@Data
@Component
@RefreshScope
@ConfigurationProperties(prefix = "ai-agent")
public class AiAgentProperties {

    private Timeouts  timeouts         = new Timeouts();
    private String    fallbackProvider = "OPENAI";
    private QueryLimits queryLimits    = new QueryLimits();
    private Kafka     kafka            = new Kafka();

    @Data
    public static class Timeouts {
        private int ollamaSeconds    = 20;
        private int openaiSeconds    = 30;
        private int anthropicSeconds = 30;
        private int geminiSeconds    = 30;
    }

    @Data
    public static class QueryLimits {
        private int maxRows = 500;
    }

    @Data
    public static class Kafka {
        private String topicAiRequests  = "ai-requests";
        private String topicAiResponses = "ai-responses";
        private String topicAuditLogs   = "audit-logs";
    }
}
