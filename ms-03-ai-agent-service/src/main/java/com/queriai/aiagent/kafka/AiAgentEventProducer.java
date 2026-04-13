package com.queriai.aiagent.kafka;

import com.queriai.aiagent.config.AiAgentProperties;
import com.queriai.aiagent.model.AiAgentDtos.AiGenerationRequest;
import com.queriai.aiagent.service.AiCallOrchestrator.CallOutcome;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Publishes AI request and response events to Kafka.
 *
 * Topics produced to:
 *   ai-requests  → emitted BEFORE the AI call (for in-flight monitoring)
 *                  Consumed by: AI Monitoring Service
 *
 *   ai-responses → emitted AFTER the AI call (with tokens, latency, success)
 *                  Consumed by: AI Monitoring Service, Audit Service
 *
 * Both events use requestId as the Kafka message key for partition
 * co-location (same request → same partition → ordered delivery to consumers).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiAgentEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final AiAgentProperties             props;

    public void publishAiRequest(AiGenerationRequest req) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",        req.getRequestId());
        event.put("userId",           req.getUserId());
        event.put("originalQuestion", req.getQuestion());
        event.put("aiProvider",       req.getResolvedProvider());
        event.put("aiMode",           req.getAiMode());
        event.put("dbType",           req.getDbType());
        // Estimate input tokens from question length (4 chars ≈ 1 token)
        event.put("inputTokens",
                req.getQuestion() != null ? req.getQuestion().length() / 4 : 0);
        event.put("timestamp", Instant.now().toString());
        event.put("service",   "ai-agent-service");

        send(props.getKafka().getTopicAiRequests(), req.getRequestId(), event);
    }

    public void publishAiResponse(AiGenerationRequest req, CallOutcome outcome,
                                   String errorCode, String errorMessage) {
        Map<String, Object> event = new HashMap<>();
        event.put("requestId",        req.getRequestId());
        event.put("userId",           req.getUserId());
        event.put("originalQuestion", req.getQuestion());
        event.put("aiMode",           req.getAiMode());
        event.put("dbType",           req.getDbType());

        if (outcome != null) {
            event.put("aiProvider",         outcome.providerKey());
            event.put("modelName",          outcome.providerDisplayName());
            event.put("outputTokens",       outcome.outputTokens());
            event.put("latencyMs",          outcome.latencyMs());
            event.put("success",            true);
            event.put("fallbackTriggered",  outcome.fallbackTriggered());
            event.put("cacheHit",           false);
        } else {
            event.put("aiProvider",  req.getResolvedProvider());
            event.put("success",     false);
            event.put("errorCode",   errorCode);
            event.put("errorMessage", errorMessage);
        }

        event.put("timestamp", Instant.now().toString());
        event.put("service",   "ai-agent-service");

        send(props.getKafka().getTopicAiResponses(), req.getRequestId(), event);
    }

    private void send(String topic, String key, Map<String, Object> event) {
        String messageKey = key != null ? key : "unknown";
        kafkaTemplate.send(topic, messageKey, event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Kafka publish failed | topic={} | {}", topic, ex.getMessage());
                });
    }
}
