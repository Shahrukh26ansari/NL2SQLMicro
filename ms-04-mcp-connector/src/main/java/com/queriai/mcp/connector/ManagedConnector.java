package com.queriai.mcp.connector;

import com.mongodb.client.MongoClient;
import lombok.Builder;
import lombok.Getter;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

/**
 * A live, pooled database connector.
 *
 * Created by a ConnectorFactory implementation and stored in the
 * Hazelcast connector pool (keyed by ConnectorSpec.connectorKey).
 *
 * Lifecycle:
 *   CREATE  → ConnectorFactory.create(spec)
 *   CACHE   → ConnectorPoolService.getOrCreate(spec)  → stored in Hazelcast IMap
 *   USE     → DatabaseExecutor.execute(connector, query)
 *   EVICT   → TTL expiry or explicit ConnectorPoolService.evict(key)
 *   CLOSE   → ManagedConnector.close()  called on eviction
 *
 * The Hazelcast IMap stores only the connectorKey → ManagedConnector mapping.
 * ManagedConnector itself is NOT serialized into Hazelcast (DataSources are
 * not serializable). We use a Hazelcast EntryListener to close the resource
 * when it is evicted.
 *
 * Pattern:
 *   A ConcurrentHashMap<String, ManagedConnector> on each pod holds
 *   the actual live references. Hazelcast tracks which keys are "alive"
 *   across the cluster. On eviction the listener calls close() on the
 *   local map entry. This gives us distributed TTL with local resource management.
 */
@Getter
@Builder
public class ManagedConnector implements AutoCloseable {

    private final String       connectorKey;
    private final String       dbType;
    private final Instant      createdAt;

    // ── SQL connectors (one will be set, other null) ──────────────────
    private final JdbcTemplate jdbcTemplate;     // MySQL or PostgreSQL
    private final Object       hikariDataSource; // HikariDataSource (kept for close())

    // ── MongoDB connector ─────────────────────────────────────────────
    private final MongoClient  mongoClient;
    private final String       mongoDatabaseName;

    // ── Allowed tables for SQL safety validation ──────────────────────
    private final java.util.List<String> allowedTables;

    public boolean isSql()   { return jdbcTemplate != null; }
    public boolean isMongo() { return mongoClient  != null; }

    /**
     * Releases underlying connection pool resources.
     * Called by ConnectorPoolService on eviction or shutdown.
     */
    @Override
    public void close() {
        if (hikariDataSource instanceof com.zaxxer.hikari.HikariDataSource hds) {
            if (!hds.isClosed()) {
                hds.close();
            }
        }
        if (mongoClient != null) {
            mongoClient.close();
        }
    }
}
