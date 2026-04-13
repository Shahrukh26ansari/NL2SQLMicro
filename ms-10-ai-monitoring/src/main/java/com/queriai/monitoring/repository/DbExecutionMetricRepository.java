package com.queriai.monitoring.repository;

import com.queriai.monitoring.model.DbExecutionMetric;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Repository
public interface DbExecutionMetricRepository extends JpaRepository<DbExecutionMetric, Long> {

    /**
     * DB-level performance breakdown: success rates, avg/max latency, cache hits.
     */
    @Query("""
        SELECT m.dbType AS dbType,
               COUNT(m) AS totalQueries,
               SUM(CASE WHEN m.success = true THEN 1 ELSE 0 END) AS successCount,
               AVG(m.executionTimeMs) AS avgExecutionMs,
               MAX(m.executionTimeMs) AS maxExecutionMs,
               SUM(CASE WHEN m.connectorCacheHit = true THEN 1 ELSE 0 END) AS cacheHits
        FROM DbExecutionMetric m
        WHERE m.createdAt >= :since
        GROUP BY m.dbType
        """)
    List<Map<String, Object>> performanceByDbType(@Param("since") Instant since);

    @Modifying
    @Transactional
    @Query("DELETE FROM DbExecutionMetric m WHERE m.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
