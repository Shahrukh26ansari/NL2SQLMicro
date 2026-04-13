package com.queriai.cache.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

/**
 * DTOs for the Cache Service REST API.
 *
 * PutRequest  → POST /api/cache/{mapName}
 * GetResponse → GET  /api/cache/{mapName}/{key}
 * LookupRequest → POST /api/cache/lookup  (compute key + get in one call)
 */
public class CacheRequest {

    // ── PUT request body ──────────────────────────────────────────────────────

    @Data
    @Builder
    @Jacksonized
    public static class PutRequest {

        @NotBlank
        private String key;

        /** The value to cache — serialized as JSON */
        private Object payload;

        private String originalQuestion;
        private String aiProvider;
        private String dbType;
        private int    rowCount;

        /** Optional TTL override in seconds (0 = use map default) */
        private int ttlSeconds;
    }

    // ── Lookup request — compute key from question + metadata ─────────────────

    @Data
    @Builder
    @Jacksonized
    public static class LookupRequest {

        @NotBlank
        private String question;

        @NotBlank
        @Pattern(regexp = "^(QUERY_RESULT|AI_RESPONSE|SCHEMA_METADATA)$",
                 message = "cacheType must be QUERY_RESULT, AI_RESPONSE, or SCHEMA_METADATA")
        private String cacheType;

        private String aiProvider;
        private String dbType;
        private String dbName;   // for SCHEMA_METADATA lookups
    }

    // ── GET / lookup response ─────────────────────────────────────────────────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GetResponse {
        private boolean hit;
        private String  key;
        private String  cacheMapName;
        private Object  payload;
        private int     rowCount;
        private String  cachedAt;
        private long    hitCount;
    }

    // ── Stats response ────────────────────────────────────────────────────────

    @Data
    @Builder
    public static class StatsResponse {
        private String  mapName;
        private long    size;
        private long    hits;
        private long    misses;
        private double  hitRatio;
        private long    evictions;
        private long    expirations;
        private long    ownedEntryCount;
        private long    nearCacheHits;
        private long    nearCacheMisses;
    }
}
