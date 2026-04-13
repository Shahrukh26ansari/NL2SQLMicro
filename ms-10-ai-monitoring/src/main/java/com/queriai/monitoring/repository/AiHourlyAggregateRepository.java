package com.queriai.monitoring.repository;

import com.queriai.monitoring.model.AiHourlyAggregate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public interface AiHourlyAggregateRepository extends JpaRepository<AiHourlyAggregate, Long> {

    Optional<AiHourlyAggregate> findByHourBucketAndAiProviderAndDbType(
            Instant hourBucket, String aiProvider, String dbType);

    List<AiHourlyAggregate> findByHourBucketBetweenOrderByHourBucketAsc(
            Instant from, Instant to);

    /**
     * Rollup of hourly aggregates by provider for the given period.
     * Used by the dashboard summary endpoint (fast — reads pre-aggregated table).
     */
    @Query("""
        SELECT h.aiProvider                AS provider,
               SUM(h.totalRequests)        AS totalRequests,
               SUM(h.successfulRequests)   AS successfulRequests,
               SUM(h.totalInputTokens)     AS totalInputTokens,
               SUM(h.totalOutputTokens)    AS totalOutputTokens,
               SUM(h.totalCostUsd)         AS totalCostUsd,
               AVG(h.avgLatencyMs)         AS avgLatencyMs
        FROM AiHourlyAggregate h
        WHERE h.hourBucket >= :since
        GROUP BY h.aiProvider
        """)
    List<Map<String, Object>> rollupByProvider(@Param("since") Instant since);

    @Modifying
    @Transactional
    @Query("DELETE FROM AiHourlyAggregate h WHERE h.hourBucket < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
