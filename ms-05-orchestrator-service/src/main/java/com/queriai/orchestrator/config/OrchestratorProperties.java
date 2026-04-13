package com.queriai.orchestrator.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Data
@Component
@RefreshScope
@ConfigurationProperties(prefix = "orchestrator")
public class OrchestratorProperties {

    private Timeouts timeouts              = new Timeouts();
    private boolean  sessionHistoryEnabled = true;
    private boolean  gatekeeperEnabled     = true;

    /** DB schema descriptions keyed by dbType: MYSQL, POSTGRESQL, MONGODB */
    private Map<String, String> databaseSchemas = new HashMap<>();

    /** Logical DB names keyed by dbType */
    private Map<String, String> databaseNames   = new HashMap<>();

    private Kafka kafka = new Kafka();

    @Data
    public static class Timeouts {
        private int gatekeeperSeconds = 5;
        private int aiAgentSeconds    = 35;
        private int mcpSeconds        = 30;
        private int cacheSeconds      = 3;
        private int sessionSeconds    = 2;
    }

    @Data
    public static class Kafka {
        private String topicAuditLogs = "audit-logs";
    }

    public String schemaFor(String dbType) {
        return databaseSchemas.getOrDefault(
                dbType != null ? dbType.toUpperCase() : "MYSQL",
                "table(id, name)");
    }

    public String dbNameFor(String dbType) {
        return databaseNames.getOrDefault(
                dbType != null ? dbType.toUpperCase() : "MYSQL",
                "default_db");
    }
}
