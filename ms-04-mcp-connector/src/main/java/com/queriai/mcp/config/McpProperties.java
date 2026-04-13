package com.queriai.mcp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Type-safe binding for the mcp.* configuration block in application.yml.
 *
 * Injected via @ConfigurationPropertiesScan — no @Value scattered across services.
 */
@Data
@ConfigurationProperties(prefix = "mcp")
public class McpProperties {

    private ConnectorPool connectorPool = new ConnectorPool();
    private Hikari        hikari        = new Hikari();
    private Query         query         = new Query();
    private Kafka         kafka         = new Kafka();

    @Data
    public static class ConnectorPool {
        /** Hazelcast TTL in minutes — connector evicted if idle this long */
        private long    ttlMinutes                = 30;
        /** Max entries in the Hazelcast connector pool map */
        private int     maxSize                   = 200;
        /** Enable Hazelcast near-cache for low-latency key lookups */
        private boolean nearCacheEnabled          = true;
        /** Near-cache TTL in seconds */
        private int     nearCacheTtlSeconds       = 60;
        /** Periodic reconcile interval in ms (cleans up stale local entries) */
        private long    healthCheckIntervalMs     = 120_000;
    }

    @Data
    public static class Hikari {
        private int  maxPoolSize          = 5;
        private int  minIdle              = 1;
        private long connectionTimeoutMs  = 10_000;
        private long idleTimeoutMs        = 600_000;
        private long maxLifetimeMs        = 1_800_000;
        private int  queryTimeoutSeconds  = 10;
        private boolean readOnly          = true;
    }

    @Data
    public static class Query {
        /** Hard ceiling on returned rows */
        private int maxRows      = 1000;
        /** Default LIMIT injected if query has none */
        private int defaultLimit = 500;
    }

    @Data
    public static class Kafka {
        private String topicQueryExecuted  = "mcp-query-executed";
        private String topicConnectorEvent = "mcp-connector-events";
        private String topicSystemErrors   = "system-errors";
    }
}
