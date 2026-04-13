package com.queriai.monitoring.consumer;

import com.queriai.monitoring.model.AiRequestMetric;
import com.queriai.monitoring.model.DbExecutionMetric;
import com.queriai.monitoring.repository.AiRequestMetricRepository;
import com.queriai.monitoring.repository.DbExecutionMetricRepository;
import com.queriai.monitoring.service.CostCalculator;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Kafka consumers for the three AI monitoring topics.
 *
 * Consumer group: ai-monitoring-group
 * Concurrency:    3 threads per listener
 * Ack mode:       BATCH — offsets committed after each batch persists to DB
 *
 * Correlation pattern:
 *   ai-requests       → creates AiRequestMetric row (partial — output tokens/latency not yet known)
 *   ai-responses      → upserts the same row via requestId (completes latency, tokens, cost)
 *   mcp-query-executed → creates separate DbExecutionMetric row
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MonitoringKafkaConsumer {

    private final AiRequestMetricRepository  aiMetricRepo;
    private final DbExecutionMetricRepository dbMetricRepo;
    private final CostCalculator             costCalc;
    private final MeterRegistry              meterRegistry;

    // ── ai-requests ───────────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@monitoringProperties.kafka.topics.aiRequests}",
        groupId = "ai-monitoring-group"
    )
    @Transactional
    public void consumeAiRequests(List<Map<String, Object>> events, Acknowledgment ack) {
        log.debug("ai-requests batch | size={}", events.size());
        int saved = 0;

        for (Map<String, Object> e : events) {
            String requestId = str(e, "requestId");
            if (requestId == null) continue;

            // Idempotency: skip if already recorded
            if (aiMetricRepo.findByRequestId(requestId).isPresent()) continue;

            String provider    = str(e, "aiProvider");
            int    inputTokens = intVal(e, "inputTokens");

            try {
                aiMetricRepo.save(AiRequestMetric.builder()
                        .requestId(requestId)
                        .aiProvider(provider != null ? provider : "UNKNOWN")
                        .modelName(str(e, "modelName"))
                        .originalQuestion(str(e, "originalQuestion"))
                        .dbType(str(e, "dbType"))
                        .inputTokens(inputTokens)
                        .outputTokens(0)
                        .totalTokens(inputTokens)
                        .latencyMs(0L)
                        .success(true)
                        .fallbackTriggered(false)
                        .cacheHit(bool(e, "cacheHit", false))
                        .estimatedCostUsd(BigDecimal.ZERO)
                        .build());
                saved++;
            } catch (Exception ex) {
                log.warn("Failed to record ai-request | reqId={} | {}", requestId, ex.getMessage());
                meterRegistry.counter("monitoring.consumer.errors", "topic", "ai-requests").increment();
            }
        }

        meterRegistry.counter("monitoring.consumer.processed", "topic", "ai-requests").increment(saved);
        ack.acknowledge();
    }

    // ── ai-responses ──────────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@monitoringProperties.kafka.topics.aiResponses}",
        groupId = "ai-monitoring-group"
    )
    @Transactional
    public void consumeAiResponses(List<Map<String, Object>> events, Acknowledgment ack) {
        log.debug("ai-responses batch | size={}", events.size());

        for (Map<String, Object> e : events) {
            String requestId = str(e, "requestId");
            if (requestId == null) continue;

            try {
                // Upsert: find existing row from ai-requests or create fresh
                AiRequestMetric metric = aiMetricRepo.findByRequestId(requestId)
                        .orElseGet(() -> AiRequestMetric.builder()
                                .requestId(requestId)
                                .aiProvider(str(e, "aiProvider") != null
                                        ? str(e, "aiProvider") : "UNKNOWN")
                                .build());

                int    outputTokens = intVal(e, "outputTokens");
                int    totalTokens  = metric.getInputTokens() + outputTokens;
                long   latencyMs    = longVal(e, "latencyMs");
                boolean success     = bool(e, "success", true);
                String provider     = metric.getAiProvider();

                BigDecimal cost = costCalc.estimate(metric.getInputTokens(), outputTokens, provider);

                metric.setOutputTokens(outputTokens);
                metric.setTotalTokens(totalTokens);
                metric.setLatencyMs(latencyMs);
                metric.setSuccess(success);
                metric.setFallbackTriggered(bool(e, "fallbackTriggered", false));
                metric.setErrorCode(str(e, "errorCode"));
                metric.setEstimatedCostUsd(cost);
                if (str(e, "modelName") != null) metric.setModelName(str(e, "modelName"));

                aiMetricRepo.save(metric);

                // Real-time Micrometer metrics — immediately visible in /actuator/prometheus
                meterRegistry.counter("ai.requests.total",
                        "provider", provider,
                        "success",  String.valueOf(success)).increment();
                meterRegistry.summary("ai.latency.ms", "provider", provider).record(latencyMs);
                meterRegistry.summary("ai.tokens.total", "provider", provider).record(totalTokens);

            } catch (Exception ex) {
                log.warn("Failed to update ai-response | reqId={} | {}", requestId, ex.getMessage());
                meterRegistry.counter("monitoring.consumer.errors", "topic", "ai-responses").increment();
            }
        }

        meterRegistry.counter("monitoring.consumer.processed",
                "topic", "ai-responses").increment(events.size());
        ack.acknowledge();
    }

    // ── mcp-query-executed ────────────────────────────────────────────────────

    @KafkaListener(
        topics  = "#{@monitoringProperties.kafka.topics.mcpQueryExecuted}",
        groupId = "ai-monitoring-group"
    )
    @Transactional
    public void consumeMcpExecuted(List<Map<String, Object>> events, Acknowledgment ack) {
        log.debug("mcp-query-executed batch | size={}", events.size());

        for (Map<String, Object> e : events) {
            try {
                String  dbType  = str(e, "dbType");
                boolean success = bool(e, "success", true);
                long    execMs  = longVal(e, "executionTimeMs");

                dbMetricRepo.save(DbExecutionMetric.builder()
                        .requestId(str(e, "requestId"))
                        .dbType(dbType != null ? dbType : "UNKNOWN")
                        .success(success)
                        .executionTimeMs(execMs)
                        .rowCount(intVal(e, "rowCount"))
                        .connectorCacheHit(bool(e, "connectorCacheHit", false))
                        .errorCode(str(e, "errorCode"))
                        .build());

                // Real-time Micrometer metrics
                meterRegistry.counter("db.queries.total",
                        "dbType",  dbType != null ? dbType : "UNKNOWN",
                        "success", String.valueOf(success)).increment();
                meterRegistry.summary("db.execution.ms",
                        "dbType",  dbType != null ? dbType : "UNKNOWN").record(execMs);

            } catch (Exception ex) {
                log.warn("Failed to record mcp-event | {}", ex.getMessage());
                meterRegistry.counter("monitoring.consumer.errors",
                        "topic", "mcp-query-executed").increment();
            }
        }

        meterRegistry.counter("monitoring.consumer.processed",
                "topic", "mcp-query-executed").increment(events.size());
        ack.acknowledge();
    }

    // ── Safe extractors ───────────────────────────────────────────────────────

    private String str(Map<String, Object> m, String key) {
        Object v = m.get(key); return v != null ? v.toString() : null;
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
