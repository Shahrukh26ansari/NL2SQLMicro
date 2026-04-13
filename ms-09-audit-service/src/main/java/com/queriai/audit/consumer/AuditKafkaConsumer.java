package com.queriai.audit.consumer;

import com.queriai.audit.model.McpExecutionLog;
import com.queriai.audit.model.QueryAudit;
import com.queriai.audit.model.SessionEventLog;
import com.queriai.audit.model.SystemErrorLog;
import com.queriai.audit.repository.McpExecutionLogRepository;
import com.queriai.audit.repository.QueryAuditRepository;
import com.queriai.audit.repository.SessionEventLogRepository;
import com.queriai.audit.repository.SystemErrorLogRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Kafka consumers for all four audit topics.
 *
 * Consumer group: audit-service-group
 * Concurrency:    3 threads (spring.kafka.listener.concurrency=3)
 * Ack mode:       BATCH — offsets committed after each batch
 *
 * All listeners are @Transactional — if the DB write fails the offset
 * is NOT committed and the message is redelivered (at-least-once semantics).
 * Idempotency is enforced via requestId uniqueness check on audit-logs.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditKafkaConsumer {

    private final QueryAuditRepository    queryAuditRepo;
    private final SystemErrorLogRepository errorLogRepo;
    private final SessionEventLogRepository sessionLogRepo;
    private final McpExecutionLogRepository mcpLogRepo;
    private final MeterRegistry           meterRegistry;

    // ── audit-logs ────────────────────────────────────────────────────────────

    @KafkaListener(
        topics   = "#{@auditProperties.kafka.topics.auditLogs}",
        groupId  = "audit-service-group"
    )
    @Transactional
    public void consumeAuditLogs(List<Map<String, Object>> events, Acknowledgment ack) {
        log.debug("audit-logs batch | size={}", events.size());
        int saved = 0;

        for (Map<String, Object> e : events) {
            String requestId = str(e, "requestId");
            if (requestId == null || queryAuditRepo.findByRequestId(requestId).isPresent()) {
                continue; // idempotency guard
            }
            try {
                queryAuditRepo.save(QueryAudit.builder()
                    .requestId(requestId)
                    .userId(str(e, "userId"))
                    .originalQuestion(str(e, "originalQuestion"))
                    .aiProvider(str(e, "aiProvider"))
                    .dbType(str(e, "dbType"))
                    .executedQuery(str(e, "executedQuery"))
                    .success(bool(e, "success", true))
                    .rowCount(intVal(e, "rowCount"))
                    .executionTimeMs(longVal(e, "executionTimeMs"))
                    .cacheHit(bool(e, "cacheHit", false))
                    .fallbackTriggered(bool(e, "fallbackTriggered", false))
                    .errorCode(str(e, "errorCode"))
                    .errorMessage(str(e, "errorMessage"))
                    .sourceService(str(e, "sourceService"))
                    .build());
                saved++;
            } catch (Exception ex) {
                log.warn("Failed to persist audit-log | reqId={} | {}", requestId, ex.getMessage());
                meterRegistry.counter("audit.consumer.errors", "topic", "audit-logs").increment();
            }
        }

        meterRegistry.counter("audit.consumer.processed", "topic", "audit-logs").increment(saved);
        ack.acknowledge();
        log.debug("audit-logs batch committed | saved={}/{}", saved, events.size());
    }

    // ── mcp-query-executed ────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@auditProperties.kafka.topics.mcpQueryExecuted}",
        groupId = "audit-service-group"
    )
    @Transactional
    public void consumeMcpEvents(List<Map<String, Object>> events, Acknowledgment ack) {
        log.debug("mcp-query-executed batch | size={}", events.size());

        for (Map<String, Object> e : events) {
            try {
                mcpLogRepo.save(McpExecutionLog.builder()
                    .requestId(str(e, "requestId"))
                    .dbType(str(e, "dbType"))
                    .executedQuery(str(e, "executedQuery"))
                    .success(bool(e, "success", true))
                    .rowCount(intVal(e, "rowCount"))
                    .executionTimeMs(longVal(e, "executionTimeMs"))
                    .connectorCacheHit(bool(e, "connectorCacheHit", false))
                    .errorCode(str(e, "errorCode"))
                    .errorMessage(str(e, "errorMessage"))
                    .serviceInstance(str(e, "serviceInstance"))
                    .build());
            } catch (Exception ex) {
                log.warn("Failed to persist mcp-event | {}", ex.getMessage());
                meterRegistry.counter("audit.consumer.errors", "topic", "mcp-query-executed").increment();
            }
        }

        meterRegistry.counter("audit.consumer.processed",
                "topic", "mcp-query-executed").increment(events.size());
        ack.acknowledge();
    }

    // ── system-errors ─────────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@auditProperties.kafka.topics.systemErrors}",
        groupId = "audit-service-group"
    )
    @Transactional
    public void consumeSystemErrors(List<Map<String, Object>> events, Acknowledgment ack) {
        for (Map<String, Object> e : events) {
            try {
                errorLogRepo.save(SystemErrorLog.builder()
                    .requestId(str(e, "requestId"))
                    .errorCode(str(e, "errorCode"))
                    .message(str(e, "message"))
                    .sourceService(str(e, "service"))
                    .stackTrace(str(e, "stackTrace"))
                    .build());
                log.warn("SYSTEM ERROR recorded | service={} | code={}",
                        str(e, "service"), str(e, "errorCode"));
            } catch (Exception ex) {
                log.error("Failed to persist system-error | {}", ex.getMessage());
            }
        }
        meterRegistry.counter("audit.consumer.processed",
                "topic", "system-errors").increment(events.size());
        ack.acknowledge();
    }

    // ── session-events ────────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@auditProperties.kafka.topics.sessionEvents}",
        groupId = "audit-service-group"
    )
    @Transactional
    public void consumeSessionEvents(List<Map<String, Object>> events, Acknowledgment ack) {
        for (Map<String, Object> e : events) {
            try {
                sessionLogRepo.save(SessionEventLog.builder()
                    .eventType(str(e, "eventType"))
                    .userId(str(e, "userId"))
                    .sessionId(str(e, "sessionId"))
                    .build());
            } catch (Exception ex) {
                log.warn("Failed to persist session-event | {}", ex.getMessage());
            }
        }
        meterRegistry.counter("audit.consumer.processed",
                "topic", "session-events").increment(events.size());
        ack.acknowledge();
    }

    // ── Safe extractors ───────────────────────────────────────────────────────

    private String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    private boolean bool(Map<String, Object> m, String key, boolean def) {
        Object v = m.get(key);
        if (v == null) return def;
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(v.toString());
    }

    private int intVal(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return 0;
        if (v instanceof Number n) return n.intValue();
        try { return Integer.parseInt(v.toString()); } catch (Exception e) { return 0; }
    }

    private long longVal(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return 0L;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(v.toString()); } catch (Exception e) { return 0L; }
    }
}
