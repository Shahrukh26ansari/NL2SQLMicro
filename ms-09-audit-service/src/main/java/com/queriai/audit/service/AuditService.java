package com.queriai.audit.service;

import com.queriai.audit.config.AuditProperties;
import com.queriai.audit.repository.McpExecutionLogRepository;
import com.queriai.audit.repository.QueryAuditRepository;
import com.queriai.audit.repository.SessionEventLogRepository;
import com.queriai.audit.repository.SystemErrorLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Audit query service and scheduled maintenance tasks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final QueryAuditRepository    queryAuditRepo;
    private final SystemErrorLogRepository errorLogRepo;
    private final SessionEventLogRepository sessionLogRepo;
    private final McpExecutionLogRepository mcpLogRepo;
    private final AuditProperties         props;

    private static final Sort CREATED_DESC = Sort.by(Sort.Direction.DESC, "createdAt");

    // ── Query methods ─────────────────────────────────────────────────────────

    public Page<?> getQueries(int page, int size, String userId,
                               String provider, String dbType) {
        var pageable = PageRequest.of(page, size, CREATED_DESC);
        if (userId   != null) return queryAuditRepo.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        if (provider != null) return queryAuditRepo.findByAiProviderOrderByCreatedAtDesc(provider, pageable);
        if (dbType   != null) return queryAuditRepo.findByDbTypeOrderByCreatedAtDesc(dbType, pageable);
        return queryAuditRepo.findAllByOrderByCreatedAtDesc(pageable);
    }

    public Page<?> getErrors(int page, int size, String service) {
        var pageable = PageRequest.of(page, size, CREATED_DESC);
        if (service != null)
            return errorLogRepo.findBySourceServiceOrderByCreatedAtDesc(service, pageable);
        return errorLogRepo.findAllByOrderByCreatedAtDesc(pageable);
    }

    public Page<?> getSessions(int page, int size, String userId) {
        var pageable = PageRequest.of(page, size, CREATED_DESC);
        if (userId != null)
            return sessionLogRepo.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        return sessionLogRepo.findAllByOrderByCreatedAtDesc(pageable);
    }

    public Page<?> getMcpExecutions(int page, int size) {
        return mcpLogRepo.findAllByOrderByCreatedAtDesc(
                PageRequest.of(page, size, CREATED_DESC));
    }

    // ── Statistics ────────────────────────────────────────────────────────────

    public Map<String, Object> getSummaryStats(int lastDays) {
        Instant since = Instant.now().minus(lastDays, ChronoUnit.DAYS);

        List<Map<String, Object>> byProvider = queryAuditRepo.aggregateByProvider(since);
        List<Map<String, Object>> byDbType   = queryAuditRepo.aggregateByDbType(since);

        return Map.of(
                "totalQueries",  queryAuditRepo.count(),
                "totalErrors",   errorLogRepo.count(),
                "totalSessions", sessionLogRepo.count(),
                "lastDays",      lastDays,
                "since",         since.toString(),
                "byProvider",    byProvider,
                "byDbType",      byDbType
        );
    }

    // ── Scheduled purge: nightly at 02:00 UTC ─────────────────────────────────

    @Scheduled(cron = "0 0 2 * * *")
    @Transactional
    public void purgeOldRecords() {
        Instant cutoff = Instant.now().minus(props.getRetentionDays(), ChronoUnit.DAYS);
        log.info("Audit purge start | cutoff={} | retentionDays={}", cutoff, props.getRetentionDays());

        int q = queryAuditRepo.deleteOlderThan(cutoff);
        int e = errorLogRepo.deleteOlderThan(cutoff);
        int s = sessionLogRepo.deleteOlderThan(cutoff);
        int m = mcpLogRepo.deleteOlderThan(cutoff);

        log.info("Audit purge complete | queries={} errors={} sessions={} mcp={}", q, e, s, m);
    }
}
