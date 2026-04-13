package com.queriai.audit.repository;

import com.queriai.audit.model.QueryAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
public interface QueryAuditRepository extends JpaRepository<QueryAudit, Long> {

    Optional<QueryAudit> findByRequestId(String requestId);

    Page<QueryAudit> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    Page<QueryAudit> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<QueryAudit> findByAiProviderOrderByCreatedAtDesc(String aiProvider, Pageable pageable);

    Page<QueryAudit> findByDbTypeOrderByCreatedAtDesc(String dbType, Pageable pageable);

    Page<QueryAudit> findBySuccessOrderByCreatedAtDesc(boolean success, Pageable pageable);

    @Query("""
        SELECT q.aiProvider         AS aiProvider,
               COUNT(q)             AS totalQueries,
               SUM(CASE WHEN q.success = true THEN 1 ELSE 0 END) AS successCount,
               AVG(q.executionTimeMs) AS avgLatencyMs
        FROM QueryAudit q
        WHERE q.createdAt >= :since
        GROUP BY q.aiProvider
        """)
    List<Map<String, Object>> aggregateByProvider(@Param("since") Instant since);

    @Query("""
        SELECT q.dbType AS dbType, COUNT(q) AS totalQueries
        FROM QueryAudit q
        WHERE q.createdAt >= :since
        GROUP BY q.dbType
        """)
    List<Map<String, Object>> aggregateByDbType(@Param("since") Instant since);

    @Modifying
    @Transactional
    @Query("DELETE FROM QueryAudit q WHERE q.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
