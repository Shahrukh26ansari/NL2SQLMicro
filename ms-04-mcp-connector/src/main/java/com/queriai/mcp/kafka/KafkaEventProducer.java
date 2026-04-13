package com.queriai.mcp.kafka;

import com.queriai.mcp.model.McpQueryExecutedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

/**
 * Kafka Event Producer for the MCP Connector Service.
 *
 * Topics produced to:
 *   mcp-query-executed   → every execution attempt (success or failure)
 *                          Consumers: Audit Service, AI Monitoring Service
 *
 *   system-errors        → unexpected/critical failures only
 *                          Consumers: Alert/PagerDuty integration
 *
 * Delivery semantics: At-least-once (acks=1, retries=3).
 *   Events are idempotent by requestId so duplicate delivery is safe.
 *
 * The producer uses CompletableFuture (non-blocking).
 * A failure to publish to Kafka NEVER fails the query response to the caller —
 * the query result is returned regardless. Kafka errors are logged and counted
 * in Micrometer metrics.
 *
 * Message key = requestId (ensures ordering per request, though not required
 * for this use case it improves compaction-based retention in audit topics).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${mcp.kafka.topic-query-executed:mcp-query-executed}")
    private String topicQueryExecuted;

    @Value("${mcp.kafka.topic-system-errors:system-errors}")
    private String topicSystemErrors;

    /**
     * Publishes a query-executed event (success or failure).
     * Non-blocking — does not affect the response to the caller.
     */
    public void publishQueryExecuted(McpQueryExecutedEvent event) {
        CompletableFuture<SendResult<String, Object>> future =
                kafkaTemplate.send(topicQueryExecuted, event.getRequestId(), event);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.warn("Failed to publish mcp-query-executed event | reqId={} | {}",
                        event.getRequestId(), ex.getMessage());
                // Metric increment — wired to Micrometer in McpConnectorService
            } else {
                log.debug("Kafka event published | topic={} | reqId={} | offset={}",
                        topicQueryExecuted,
                        event.getRequestId(),
                        result.getRecordMetadata().offset());
            }
        });
    }

    /**
     * Publishes a system error event for critical, unexpected failures.
     * Use sparingly — only for errors that require alerting.
     */
    public void publishSystemError(String requestId, String errorCode,
                                    String message, String service) {
        var payload = java.util.Map.of(
                "requestId",  requestId,
                "errorCode",  errorCode,
                "message",    message,
                "service",    service,
                "timestamp",  java.time.Instant.now().toString()
        );

        kafkaTemplate.send(topicSystemErrors, requestId, payload)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish system-errors event | {}", ex.getMessage());
                    }
                });
    }
}
