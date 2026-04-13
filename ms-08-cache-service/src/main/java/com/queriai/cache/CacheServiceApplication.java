package com.queriai.cache;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – Cache Service (Microservice #4)
 *
 * Dedicated distributed caching layer backed by Hazelcast IMDG.
 *
 * WHY a dedicated Cache Service instead of each microservice
 * running its own Hazelcast node?
 *
 *   1. SINGLE SOURCE OF TRUTH — all services read/write the same
 *      cache. A query cached by one Orchestrator pod is available
 *      to ALL Orchestrator pods without a Hazelcast cluster member
 *      embedded in each.
 *
 *   2. INDEPENDENT SCALING — cache memory can be scaled independently
 *      of business logic. Add Cache Service pods to grow the data grid
 *      without touching Orchestrator or AI Agent deployments.
 *
 *   3. OBSERVABILITY — cache hit rates, sizes, and eviction counts
 *      live in one place. Single Grafana dashboard.
 *
 *   4. RESILIENCE — cache pod crashes don't take down business logic
 *      pods. Services degrade gracefully (cache miss → slow path).
 *
 * Three named caches managed:
 *   query-results    → NL query results (TTL 5min)
 *   ai-responses     → raw AI-generated SQL (TTL 10min)
 *   schema-metadata  → DB schema context for AI prompts (TTL 1h)
 *
 * All caches use near-cache for ultra-low read latency on hot keys.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableCaching
@EnableScheduling
public class CacheServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(CacheServiceApplication.class, args);
    }
}
