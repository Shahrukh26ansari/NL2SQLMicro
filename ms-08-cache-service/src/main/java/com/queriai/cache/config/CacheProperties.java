package com.queriai.cache.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Type-safe binding for the cache.* block in application.yml.
 * Each named cache has independent TTL, max-size, and near-cache settings.
 */
@Data
@ConfigurationProperties(prefix = "cache")
public class CacheProperties {

    private CacheConfig queryResults   = new CacheConfig("query-results",   300,  10000, 30);
    private CacheConfig aiResponses    = new CacheConfig("ai-responses",    600,  5000,  60);
    private CacheConfig schemaMetadata = new CacheConfig("schema-metadata", 3600, 500,   300);
    private Kafka kafka = new Kafka();

    @Data
    public static class CacheConfig {
        private String mapName;
        private int    ttlSeconds;
        private int    maxSize;
        private int    nearCacheTtl;

        public CacheConfig() {}

        public CacheConfig(String mapName, int ttlSeconds, int maxSize, int nearCacheTtl) {
            this.mapName      = mapName;
            this.ttlSeconds   = ttlSeconds;
            this.maxSize      = maxSize;
            this.nearCacheTtl = nearCacheTtl;
        }
    }

    @Data
    public static class Kafka {
        private String topicCacheEvents = "cache-events";
    }
}
