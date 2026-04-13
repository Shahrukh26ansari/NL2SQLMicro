package com.queriai.monitoring.repository;

import com.queriai.monitoring.model.AiRequestMetric;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public interface AiRequestMetricRepository extends JpaRepository<AiRequestMetric, Long> {

    Optional<AiRequestMetric> findByRequestId(String requestId);

    /**
     * Token usage and cost aggregated by provider over a time window.
     * Returns: provider, totalInputTokens, totalOutputTokens, totalTokens,
     *          totalCostUsd, totalRequests, avgLatencyMs
     */
    @Query("""
        SELECT m.aiProvider              AS provider,
               SUM(m.inputTokens)        AS totalInputTokens,
               SUM(m.outputTokens)       AS totalOutputTokens,
               SUM(m.totalTokens)        AS totalTokens,
               SUM(m.estimatedCostUsd)   AS totalCostUsd,
               COUNT(m)                  AS totalRequests,
               AVG(m.latencyMs)          AS avgLatencyMs
        FROM AiRequestMetric m
        WHERE m.createdAt >= :since
        GROUP BY m.aiProvider
        ORDER BY totalRequests DESC
        """)
    List<Map<String, Object>> usageByProvider(@Param("since") Instant since);

    /**
     * Hourly token usage for time-series charts (native query for DATE_FORMAT).
     */
    @Query(value = """
        SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:00:00') AS hourBucket,
               ai_provider                                   AS aiProvider,
               SUM(total_tokens)                            AS totalTokens,
               SUM(estimated_cost_usd)                      AS totalCostUsd,
               COUNT(*)                                      AS requests,
               AVG(latency_ms)                              AS avgLatencyMs
        FROM ai_request_metric
        WHERE created_at >= :since
        GROUP BY hourBucket, ai_provider
        ORDER BY hourBucket ASC
        """, nativeQuery = true)
    List<Map<String, Object>> hourlyUsage(@Param("since") Instant since);

    /**
     * Error rate, fallback rate, cache hit rate by provider.
     */
    @Query("""
        SELECT m.aiProvider AS provider,
               COUNT(m)     AS total,
               SUM(CASE WHEN m.success = false         THEN 1 ELSE 0 END) AS errors,
               SUM(CASE WHEN m.fallbackTriggered = true THEN 1 ELSE 0 END) AS fallbacks,
               SUM(CASE WHEN m.cacheHit = true          THEN 1 ELSE 0 END) AS cacheHits
        FROM AiRequestMetric m
        WHERE m.createdAt >= :since
        GROUP BY m.aiProvider
        """)
    List<Map<String, Object>> errorRateByProvider(@Param("since") Instant since);

    /**
     * Latency statistics (avg/max) by provider. Native for performance.
     */
    @Query(value = """
        SELECT ai_provider AS provider,
               AVG(latency_ms) AS avgMs,
               MAX(latency_ms) AS maxMs,
               COUNT(*)        AS requests
        FROM ai_request_metric
        WHERE created_at >= :since AND success = true
        GROUP BY ai_provider
        """, nativeQuery = true)
    List<Map<String, Object>> latencyByProvider(@Param("since") Instant since);

    /**
     * Total estimated cost in the given period.
     */
    @Query("""
        SELECT COALESCE(SUM(m.estimatedCostUsd), 0)
        FROM AiRequestMetric m
        WHERE m.createdAt >= :since
        """)
    BigDecimal totalCostSince(@Param("since") Instant since);

    @Modifying
    @Transactional
    @Query("DELETE FROM AiRequestMetric m WHERE m.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
