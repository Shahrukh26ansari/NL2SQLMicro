package com.queriai.mcp.config;

import com.hazelcast.core.EntryEvent;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.map.listener.EntryEvictedListener;
import com.hazelcast.map.listener.EntryExpiredListener;
import com.hazelcast.map.listener.EntryRemovedListener;
import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.factory.ConnectorFactoryRouter;
import com.queriai.mcp.model.ConnectorSpec;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Connector Pool Service
 * ─────────────────────────────────────────────────────────────────────────
 * Manages the lifecycle of ManagedConnector instances using a two-layer
 * caching strategy:
 *
 * Layer 1 — LOCAL ConcurrentHashMap (per pod):
 *   Holds the actual live DataSource / MongoClient objects.
 *   These are NOT serializable so they cannot go into Hazelcast directly.
 *
 * Layer 2 — Hazelcast IMap<String, Boolean> (distributed):
 *   Tracks which connectorKeys are "alive" across the cluster.
 *   TTL is enforced here. When a key expires, the EntryListener fires
 *   and closes the local resource.
 *
 * Flow:
 *   getOrCreate(spec):
 *     1. Check Hazelcast key alive → check local map → CACHE HIT
 *     2. Miss → ConnectorFactoryRouter.create(spec) → store in both maps
 *
 *   Eviction:
 *     Hazelcast TTL expires → EntryListener.entryExpired() →
 *     local map.remove(key).close()
 *
 * Why not store ManagedConnector directly in Hazelcast?
 *   DataSources (HikariCP) and MongoClients contain thread pools and
 *   sockets. They are not Java-serializable. Hazelcast stores values by
 *   serializing them. This two-map pattern is the standard workaround.
 *
 * Thread safety:
 *   ConcurrentHashMap.computeIfAbsent ensures only one factory.create()
 *   runs per key even under concurrent requests.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConnectorPoolService {

    private static final String POOL_MAP = "mcp-connector-pool";

    private final HazelcastInstance       hz;
    private final ConnectorFactoryRouter  router;
    private final McpProperties           props;

    /** Local live-connector store (not distributed) */
    private final ConcurrentHashMap<String, ManagedConnector> localPool
            = new ConcurrentHashMap<>();

    private IMap<String, Boolean> hzAliveMap;

    @PostConstruct
    void init() {
        hzAliveMap = hz.getMap(POOL_MAP);
        // Register eviction/expiry listener to close local resources
        hzAliveMap.addEntryListener(new PoolEvictionListener(), true);
        log.info("ConnectorPoolService initialised | hazelcast-map={}", POOL_MAP);
    }

    /**
     * Returns a live connector for the given spec.
     * Creates one if not cached. Thread-safe.
     *
     * @param spec  connection specification with a stable connectorKey
     * @return      (connector, cacheHit) pair
     */
    public ConnectorLookupResult getOrCreate(ConnectorSpec spec) {
        String key = spec.getConnectorKey();

        // Fast path: local hit (most requests)
        ManagedConnector existing = localPool.get(key);
        if (existing != null && hzAliveMap.containsKey(key)) {
            log.debug("Connector cache HIT | key={} | type={}", key, spec.getDbType());
            return new ConnectorLookupResult(existing, true);
        }

        // Slow path: create new connector
        ManagedConnector connector = localPool.computeIfAbsent(key, k -> {
            log.info("Connector cache MISS — creating | key={} | type={}", key, spec.getDbType());
            return router.create(spec);
        });

        // Register in Hazelcast with TTL
        long ttlMinutes = props.getConnectorPool().getTtlMinutes();
        hzAliveMap.put(key, Boolean.TRUE, ttlMinutes, TimeUnit.MINUTES);

        return new ConnectorLookupResult(connector, false);
    }

    /**
     * Explicitly evicts a connector (e.g. after connection failure).
     * The connector is closed and removed from both layers.
     */
    public void evict(String connectorKey) {
        log.info("Evicting connector | key={}", connectorKey);
        hzAliveMap.delete(connectorKey);
        ManagedConnector removed = localPool.remove(connectorKey);
        if (removed != null) {
            try { removed.close(); }
            catch (Exception ex) { log.warn("Error closing evicted connector | key={}", connectorKey, ex); }
        }
    }

    /** Returns count of active connectors on this pod */
    public int localPoolSize() { return localPool.size(); }

    /** Periodic health check — evicts connectors whose Hazelcast TTL expired
     *  but whose local entry was somehow not cleaned up. */
    @Scheduled(fixedRateString = "${mcp.connector-pool.health-check-interval-ms:120000}")
    void reconcilePool() {
        localPool.keySet().stream()
                .filter(key -> !hzAliveMap.containsKey(key))
                .forEach(staleKey -> {
                    log.debug("Reconcile: closing stale connector | key={}", staleKey);
                    ManagedConnector stale = localPool.remove(staleKey);
                    if (stale != null) {
                        try { stale.close(); }
                        catch (Exception ex) { log.warn("Error closing stale connector", ex); }
                    }
                });
    }

    @PreDestroy
    void shutdown() {
        log.info("Shutting down connector pool | active={}", localPool.size());
        localPool.values().forEach(c -> {
            try { c.close(); }
            catch (Exception ex) { log.warn("Error closing connector on shutdown", ex); }
        });
        localPool.clear();
    }

    // ── Inner types ───────────────────────────────────────────────────────────

    public record ConnectorLookupResult(ManagedConnector connector, boolean cacheHit) {}

    /**
     * Listens for Hazelcast eviction / expiry events and closes the
     * corresponding local resource. Runs on the Hazelcast event thread.
     */
    private class PoolEvictionListener
            implements EntryEvictedListener<String, Boolean>,
                       EntryExpiredListener<String, Boolean>,
                       EntryRemovedListener<String, Boolean> {

        @Override
        public void entryEvicted(EntryEvent<String, Boolean> event) { closeLocal(event.getKey()); }

        @Override
        public void entryExpired(EntryEvent<String, Boolean> event) { closeLocal(event.getKey()); }

        @Override
        public void entryRemoved(EntryEvent<String, Boolean> event) { closeLocal(event.getKey()); }

        private void closeLocal(String key) {
            ManagedConnector c = localPool.remove(key);
            if (c != null) {
                log.info("Closing evicted connector | key={} | type={}", key, c.getDbType());
                try { c.close(); }
                catch (Exception ex) { log.warn("Error closing connector | key={}", key, ex); }
            }
        }
    }
}
