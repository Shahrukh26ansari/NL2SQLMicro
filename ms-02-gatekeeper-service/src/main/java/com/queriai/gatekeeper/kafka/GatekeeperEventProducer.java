package com.queriai.gatekeeper.kafka;

import com.queriai.gatekeeper.config.GatekeeperProperties;
import com.queriai.gatekeeper.model.GatekeeperRequest;
import com.queriai.gatekeeper.model.GatekeeperResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Publishes gatekeeper events to Kafka.
 *
 * Topics produced to:
 *
 *   audit-logs    → every VALIDATED request (consumed by Audit Service)
 *   system-errors → SECURITY_VIOLATION events (consumed by Audit + Monitoring)
 *
 * All publishes are fire-and-forget (async). A Kafka failure never
 * prevents the gatekeeper from returning a response to the caller.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatekeeperEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final GatekeeperProperties          props;

    /**
     * Emits an audit-log event for a successfully validated request.
     * Consumed by the Audit Service for storage in query_audit table.
     */
    public void publishAuditLog(GatekeeperRequest req, GatekeeperResponse resp) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",        resp.getRequestId());
        event.put("userId",           req.getUserId());
        event.put("originalQuestion", req.getQuery());
        event.put("aiProvider",       resp.getResolvedProvider());
        event.put("dbType",           resp.getDbType());
        event.put("aiMode",           resp.getAiMode());
        event.put("complexityScore",  resp.getComplexityScore());
        event.put("success",          true);
        event.put("sourceService",    "gatekeeper-service");
        event.put("timestamp",        Instant.now().toString());

        kafkaTemplate.send(props.getKafka().getTopicAuditLogs(),
                        req.getRequestId(), event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Audit event publish failed: {}", ex.getMessage());
                });
    }

    /**
     * Emits a rejection event (validation failure, rate limit, etc.).
     */
    public void publishRejection(GatekeeperRequest req, String errorCode) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",     req.getRequestId());
        event.put("userId",        req.getUserId());
        event.put("errorCode",     errorCode);
        event.put("success",       false);
        event.put("sourceService", "gatekeeper-service");
        event.put("timestamp",     Instant.now().toString());

        kafkaTemplate.send(props.getKafka().getTopicAuditLogs(),
                req.getRequestId() != null ? req.getRequestId() : "unknown", event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Rejection event publish failed: {}", ex.getMessage());
                });
    }

    /**
     * Emits a security violation event for ops alerting.
     * Sent to system-errors topic for immediate attention.
     */
    public void publishSecurityViolation(GatekeeperRequest req, String patternId) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",     req.getRequestId());
        event.put("userId",        req.getUserId());
        event.put("clientIp",      req.getClientIp());
        event.put("errorCode",     "SECURITY_VIOLATION");
        // patternId is intentionally NOT included in the Kafka event
        // to avoid leaking detection logic to log consumers
        event.put("message",       "Prompt injection attempt detected");
        event.put("service",       "gatekeeper-service");
        event.put("timestamp",     Instant.now().toString());

        kafkaTemplate.send(props.getKafka().getTopicSystemErrors(),
                req.getRequestId() != null ? req.getRequestId() : "unknown", event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Security event publish failed: {}", ex.getMessage());
                });
    }
}
