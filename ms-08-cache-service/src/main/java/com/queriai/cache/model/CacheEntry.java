package com.queriai.cache.model;

import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Serializable wrapper for all cache entries.
 *
 * Stored in Hazelcast IMap — MUST implement Serializable.
 * Hazelcast serializes values when replicating to backup partitions.
 *
 * The `payload` field holds the actual cached data:
 *   - For query-results:   List<Map<String, Object>> (result rows)
 *   - For ai-responses:    String (raw SQL/MQL)
 *   - For schema-metadata: String (schema description for AI prompt)
 *
 * Metadata fields (hitCount, createdAt, lastAccessedAt) are updated
 * by the CacheService and are useful for cache analytics dashboards.
 */
@Data
@Builder
@Jacksonized
public class CacheEntry implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The cache map this entry belongs to */
    private String cacheMapName;

    /** The deterministic SHA-256 cache key */
    private String key;

    /** Original (pre-hash) question — stored for debugging only */
    private String originalQuestion;

    /** AI provider used (for query-results and ai-responses entries) */
    private String aiProvider;

    /** Database type (for query-results entries) */
    private String dbType;

    /**
     * The actual cached payload.
     * Typed as Object for flexibility — JSON deserialises to:
     *   String              for ai-responses, schema-metadata
     *   List<Map<...>>      for query-results
     */
    private Object payload;

    /** Row count (for query-results entries — quick stats without deserialising payload) */
    private int rowCount;

    /** When this entry was first stored */
    private Instant createdAt;

    /** When this entry was last read */
    private Instant lastAccessedAt;

    /** Total number of cache hits for this key since creation */
    private long hitCount;
}
