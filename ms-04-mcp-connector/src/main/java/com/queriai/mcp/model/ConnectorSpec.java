package com.queriai.mcp.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

/**
 * Runtime connection specification provided by the caller (Orchestrator Service).
 *
 * This replaces the static application.yml database config from the monolith.
 * The caller owns the connection details — this service only creates the connector.
 *
 * The connectorKey is a stable hash the caller derives from the spec.
 * It is used as the Hazelcast cache key — the same key always resolves
 * to the same pooled connection, avoiding duplicate HikariCP pools.
 *
 * SECURITY NOTE:
 *   - Credentials travel over an internal cluster network (never the internet).
 *   - In production, credentials should be resolved from Vault/K8s Secrets
 *     by the Orchestrator and injected here. Never store them in Kafka events.
 *   - The MCP service validates that dbType is in the allowed set before use.
 */
@Data
@Builder
@Jacksonized
public class ConnectorSpec {

    /**
     * Stable cache key for this connection.
     * Typically: SHA-256(host + port + database + username)
     * Computed by the Orchestrator; passed here to avoid recomputation.
     */
    @NotBlank
    private String connectorKey;

    /**
     * Database type: MYSQL | POSTGRESQL | MONGODB
     * Drives Factory selection.
     */
    @NotBlank
    @Pattern(regexp = "^(MYSQL|POSTGRESQL|MONGODB)$",
             message = "dbType must be MYSQL, POSTGRESQL, or MONGODB")
    private String dbType;

    // ── SQL (MySQL / PostgreSQL) fields ───────────────────────────────────

    /** JDBC URL.  e.g. jdbc:mysql://db-host:3306/employees */
    private String jdbcUrl;

    /** DB username */
    private String username;

    /**
     * DB password.
     * In production, pass a short-lived credential from Vault.
     * Never log this field — excluded from toString via @ToString.Exclude on field.
     */
    private String password;

    // ── MongoDB fields ────────────────────────────────────────────────────

    /** MongoDB connection URI. e.g. mongodb://user:pass@mongo-host:27017/orders */
    private String mongoUri;

    /** Logical database name within the MongoDB instance */
    private String mongoDatabaseName;

    // ── Schema context (for SQL validation) ──────────────────────────────

    /**
     * Comma-separated allowed table names for this database.
     * Used by SqlSafetyValidator to reject queries referencing unknown tables.
     * e.g. "employees,departments,salaries"
     */
    private String allowedTables;

    // ── Helpers ───────────────────────────────────────────────────────────

    public boolean isSql()   { return "MYSQL".equals(dbType) || "POSTGRESQL".equals(dbType); }
    public boolean isMongo() { return "MONGODB".equals(dbType); }
    public boolean isMysql() { return "MYSQL".equals(dbType); }

    @Override
    public String toString() {
        // Deliberately exclude password and mongoUri (may contain credentials)
        return "ConnectorSpec{key='%s', dbType='%s', jdbcUrl='%s', user='%s'}"
                .formatted(connectorKey, dbType, jdbcUrl, username);
    }
}
