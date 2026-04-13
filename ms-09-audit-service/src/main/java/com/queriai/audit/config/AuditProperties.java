package com.queriai.audit.config;

import jakarta.annotation.Resource;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "audit")
public class AuditProperties {
    private Kafka  kafka          = new Kafka();
    private int    retentionDays  = 90;
    private int    batchSize      = 50;

    @Data
    public static class Kafka {
        private Topics topics = new Topics();

        @Data
        public static class Topics {
            private String auditLogs        = "audit-logs";
            private String mcpQueryExecuted = "mcp-query-executed";
            private String systemErrors     = "system-errors";
            private String sessionEvents    = "session-events";
        }
    }
}
