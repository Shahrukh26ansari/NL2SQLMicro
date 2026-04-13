package com.queriai.orchestrator.kafka;

import com.queriai.orchestrator.config.OrchestratorProperties;
import com.queriai.orchestrator.model.OrchestratorModels.PipelineContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Publishes pipeline execution audit events to Kafka topic "audit-logs".
 * Consumed by the Audit Service for persistence.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrchestratorEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final OrchestratorProperties        props;

    public void publishAuditLog(PipelineContext ctx, boolean success, String errorCode) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",        ctx.getRequestId());
        event.put("userId",           ctx.getUserId());
        event.put("originalQuestion", ctx.getOriginalQuestion());
        event.put("aiProvider",       ctx.getProviderUsed());
        event.put("dbType",           ctx.getDbType());
        event.put("executedQuery",    ctx.getGeneratedQuery());
        event.put("success",          success);
        event.put("rowCount",         ctx.getRowCount());
        event.put("executionTimeMs",  ctx.elapsedMs());
        event.put("cacheHit",         ctx.isCacheHit());
        event.put("fallbackTriggered", ctx.isFallbackTriggered());
        event.put("errorCode",        errorCode);
        event.put("sourceService",    "orchestrator-service");
        event.put("timestamp",        Instant.now().toString());

        String key = ctx.getRequestId() != null ? ctx.getRequestId() : "unknown";
        kafkaTemplate.send(props.getKafka().getTopicAuditLogs(), key, event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Audit log publish failed: {}", ex.getMessage());
                });
    }
}
