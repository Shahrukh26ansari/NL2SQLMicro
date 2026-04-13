package com.queriai.cache.service;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.queriai.cache.config.CacheProperties;
import com.queriai.cache.kafka.CacheEventProducer;
import com.queriai.cache.model.CacheEntry;
import com.queriai.cache.model.CacheKey;
import com.queriai.cache.model.CacheRequest;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * CacheStoreService — core business logic for all cache operations.
 *
 * Three named Hazelcast IMaps are managed:
 *   query-results    → full query execution results (rows + metadata)
 *   ai-responses     → raw AI-generated SQL/MQL strings
 *   schema-metadata  → DB schema descriptions for AI prompt building
 *
 * Each operation:
 *   1. Resolves the correct IMap by name
 *   2. Executes the get/put/evict on Hazelcast
 *   3. Records Micrometer metrics (hit/miss/put/evict counters)
 *   4. Emits a Kafka cache-events message (async, non-blocking)
 *
 * Cache invalidation strategy:
 *   - TTL-based (Hazelcast evicts automatically)
 *   - Explicit eviction via DELETE /api/cache/{mapName}/{key}
 *   - Full map flush via DELETE /api/cache/{mapName}  (admin only)
 *   - Pattern-based invalidation via evictByPrefix(mapName, prefix)
 *     useful when a DB schema changes: evict all "schema|db_name" keys
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CacheStoreService {

    private final HazelcastInstance  hz;
    private final CacheProperties    props;
    private final CacheEventProducer eventProducer;
    private final MeterRegistry      meterRegistry;

    // ── GET ───────────────────────────────────────────────────────────────────

    /**
     * Retrieves a cache entry by key from the named map.
     * Updates lastAccessedAt and hitCount on a hit.
     */
    public Optional<CacheEntry> get(String mapName, String key) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);
        CacheEntry entry = map.get(key);

        if (entry != null) {
            // Update access metadata in-place (background — don't block)
            entry.setLastAccessedAt(Instant.now());
            entry.setHitCount(entry.getHitCount() + 1);
            map.setAsync(key, entry,
                    ttlFor(mapName), TimeUnit.SECONDS);

            meterRegistry.counter("cache.operations",
                    "map", mapName, "result", "hit").increment();
            eventProducer.publishHit(mapName, key, entry.getOriginalQuestion());
            log.debug("Cache HIT | map={} | key={}", mapName, shorten(key));
        } else {
            meterRegistry.counter("cache.operations",
                    "map", mapName, "result", "miss").increment();
            eventProducer.publishMiss(mapName, key);
            log.debug("Cache MISS | map={} | key={}", mapName, shorten(key));
        }

        return Optional.ofNullable(entry);
    }

    /**
     * Convenience lookup that computes the key from the request fields.
     * Callers pass the raw question + metadata; key computation is centralised here.
     */
    public Optional<CacheEntry> lookup(CacheRequest.LookupRequest req) {
        String key     = computeKey(req);
        String mapName = mapNameFor(req.getCacheType());
        return get(mapName, key);
    }

    // ── PUT ───────────────────────────────────────────────────────────────────

    /**
     * Stores a cache entry with the configured TTL.
     * If ttlSeconds in the request is > 0, uses that override.
     */
    public void put(String mapName, CacheRequest.PutRequest req) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);

        CacheEntry entry = CacheEntry.builder()
                .cacheMapName(mapName)
                .key(req.getKey())
                .originalQuestion(req.getOriginalQuestion())
                .aiProvider(req.getAiProvider())
                .dbType(req.getDbType())
                .payload(req.getPayload())
                .rowCount(req.getRowCount())
                .createdAt(Instant.now())
                .lastAccessedAt(Instant.now())
                .hitCount(0L)
                .build();

        int ttl = req.getTtlSeconds() > 0 ? req.getTtlSeconds() : ttlFor(mapName);
        map.put(req.getKey(), entry, ttl, TimeUnit.SECONDS);

        meterRegistry.counter("cache.operations",
                "map", mapName, "result", "put").increment();
        meterRegistry.gauge("cache.size", map, IMap::size);

        log.debug("Cache PUT | map={} | key={} | ttl={}s",
                mapName, shorten(req.getKey()), ttl);
    }

    // ── EVICT ─────────────────────────────────────────────────────────────────

    /** Evicts a single entry by key. */
    public boolean evict(String mapName, String key) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);
        boolean existed = map.remove(key) != null;

        if (existed) {
            meterRegistry.counter("cache.operations",
                    "map", mapName, "result", "evict").increment();
            log.info("Cache EVICT | map={} | key={}", mapName, shorten(key));
        }
        return existed;
    }

    /** Flushes all entries from a named map. Use with caution. */
    public int flushMap(String mapName) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);
        int size = map.size();
        map.clear();
        log.info("Cache FLUSH | map={} | cleared={} entries", mapName, size);
        return size;
    }

    /**
     * Evicts all entries whose key starts with the given prefix.
     * Used for schema invalidation: evictByPrefix("schema-metadata", sha256("schema|db_orders"))
     * or wildcard invalidation when a database config changes.
     */
    public int evictByPrefix(String mapName, String keyPrefix) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);
        var keysToEvict = map.keySet().stream()
                .filter(k -> k.startsWith(keyPrefix))
                .toList();
        keysToEvict.forEach(map::remove);
        log.info("Cache EVICT_PREFIX | map={} | prefix={} | removed={}",
                mapName, keyPrefix, keysToEvict.size());
        return keysToEvict.size();
    }

    // ── STATS ─────────────────────────────────────────────────────────────────

    public CacheRequest.StatsResponse stats(String mapName) {
        IMap<String, CacheEntry> map = hz.getMap(mapName);
        var localStats = map.getLocalMapStats();

        long hits   = localStats.getHits();
        long misses = localStats.getGetOperationCount() - hits;
        double hitRatio = (hits + misses) == 0 ? 0.0
                : (double) hits / (hits + misses);

        return CacheRequest.StatsResponse.builder()
                .mapName(mapName)
                .size((long) map.size())
                .hits(hits)
                .misses(Math.max(0, misses))
                .hitRatio(Math.round(hitRatio * 1000) / 1000.0)
                .evictions(localStats.getEvictionCount())
                .expirations(localStats.getExpirationCount())
                .ownedEntryCount(localStats.getOwnedEntryCount())
                .nearCacheHits(localStats.getNearCacheStats() != null
                        ? localStats.getNearCacheStats().getHits() : 0L)
                .nearCacheMisses(localStats.getNearCacheStats() != null
                        ? localStats.getNearCacheStats().getMisses() : 0L)
                .build();
    }

    // ── Key computation ───────────────────────────────────────────────────────

    public String computeKey(CacheRequest.LookupRequest req) {
        return switch (req.getCacheType()) {
            case "QUERY_RESULT"    -> CacheKey.forQueryResult(
                    req.getQuestion(), req.getDbType(), req.getAiProvider());
            case "AI_RESPONSE"     -> CacheKey.forAiResponse(
                    req.getQuestion(), req.getAiProvider());
            case "SCHEMA_METADATA" -> CacheKey.forSchema(req.getDbName());
            default -> throw new IllegalArgumentException(
                    "Unknown cacheType: " + req.getCacheType());
        };
    }

    public String mapNameFor(String cacheType) {
        return switch (cacheType) {
            case "QUERY_RESULT"    -> props.getQueryResults().getMapName();
            case "AI_RESPONSE"     -> props.getAiResponses().getMapName();
            case "SCHEMA_METADATA" -> props.getSchemaMetadata().getMapName();
            default -> throw new IllegalArgumentException(
                    "Unknown cacheType: " + cacheType);
        };
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private int ttlFor(String mapName) {
        if (mapName.equals(props.getQueryResults().getMapName()))
            return props.getQueryResults().getTtlSeconds();
        if (mapName.equals(props.getAiResponses().getMapName()))
            return props.getAiResponses().getTtlSeconds();
        if (mapName.equals(props.getSchemaMetadata().getMapName()))
            return props.getSchemaMetadata().getTtlSeconds();
        return 300;
    }

    private String shorten(String key) {
        return key.length() > 12 ? key.substring(0, 12) + "..." : key;
    }
}
