package com.queriai.mcp.factory;

import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.model.ConnectorSpec;

/**
 * Factory contract for creating database connectors at runtime.
 *
 * ── Extensibility Design ─────────────────────────────────────────────────
 * To add a new database type (e.g. Oracle, MSSQL, Snowflake):
 *   1. Create a new class implementing ConnectorFactory
 *   2. Annotate it with @Component
 *   3. Override supports() to return true for your dbType string
 *   4. Implement create() to build a ManagedConnector
 *   No other code changes needed — ConnectorFactoryRouter picks it up automatically.
 *
 * ── Implementations ──────────────────────────────────────────────────────
 *   MySqlConnectorFactory      → supports("MYSQL")
 *   PostgresConnectorFactory   → supports("POSTGRESQL")
 *   MongoDbConnectorFactory    → supports("MONGODB")
 *
 * ── Contract ─────────────────────────────────────────────────────────────
 *   create() MUST return a fully connected, test-pinged connector.
 *   It MUST throw ConnectorCreationException on any failure.
 *   It MUST NOT return null.
 */
public interface ConnectorFactory {

    /**
     * Returns true if this factory handles the given database type.
     * @param dbType "MYSQL" | "POSTGRESQL" | "MONGODB" | ...
     */
    boolean supports(String dbType);

    /**
     * Creates a live, ready-to-use database connector from the spec.
     *
     * This is called ONLY on cache miss — i.e., the first request to
     * a given database instance. Subsequent requests reuse the cached connector.
     *
     * @param spec  runtime connection specification
     * @return      a fully initialised ManagedConnector
     * @throws ConnectorCreationException if the connection cannot be established
     */
    ManagedConnector create(ConnectorSpec spec);
}
