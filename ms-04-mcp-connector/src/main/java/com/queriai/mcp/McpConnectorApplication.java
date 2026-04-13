package com.queriai.mcp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – MCP Connector Service  (Microservice #3)
 *
 * MCP = Model Context Protocol Connector
 *
 * Responsibilities:
 *   1. Accept a database type + connection spec from the Orchestrator
 *   2. Dynamically create a live DB connector at runtime (Factory Pattern)
 *   3. Cache the connector in Hazelcast (avoid connection churn)
 *   4. Execute a validated SQL / MQL query
 *   5. Return typed result rows
 *   6. Emit Kafka events for every query execution (audit + monitoring)
 *   7. Manage connector lifecycle (TTL eviction, graceful close)
 *
 * Key design decisions vs. the monolith:
 *   MONOLITH: Connections created at startup from static YAML config.
 *   MCP SERVICE: Connections created on-demand from the request payload.
 *     → No hardcoded DB config in this service.
 *     → The caller (Orchestrator) provides the connection spec.
 *     → Connectors are pooled in Hazelcast so the second call to the
 *       same DB is free — no connection overhead.
 *
 * Supported databases (extensible via ConnectorFactory):
 *   - MySQL
 *   - PostgreSQL
 *   - MongoDB
 *   - (Future: Oracle, MSSQL, Snowflake — add a new ConnectorFactory impl)
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling   // for periodic connector health checks
public class McpConnectorApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpConnectorApplication.class, args);
    }
}
