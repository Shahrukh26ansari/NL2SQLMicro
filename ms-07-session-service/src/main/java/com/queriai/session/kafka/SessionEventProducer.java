package com.queriai.session.kafka;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * Publishes session lifecycle events to Kafka topic "session-events".
 *
 * Event types:
 *   SESSION_CREATED     → new user, first request
 *   SESSION_INVALIDATED → logout or admin action
 *
 * Consumed by:
 *   - Audit & Logging Service → track user login/logout patterns
 *   - AI Monitoring Service   → correlate session count with AI usage
 *
 * Note: Session updates (preference changes, history appends) are NOT
 * published to Kafka — they are too high-frequency and low-value for
 * downstream consumers. Only lifecycle events are emitted.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${session.kafka.topic-session-events:session-events}")
    private String topic;

    public void publishCreated(String userId, String sessionId) {
        publish("SESSION_CREATED", userId, sessionId);
    }

    public void publishInvalidated(String userId, String sessionId) {
        publish("SESSION_INVALIDATED", userId, sessionId);
    }

    private void publish(String eventType, String userId, String sessionId) {
        var event = Map.of(
                "eventType", eventType,
                "userId",    userId,
                "sessionId", sessionId,
                "timestamp", Instant.now().toString(),
                "service",   "session-service"
        );
        kafkaTemplate.send(topic, userId, event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Session event publish failed: {}", ex.getMessage());
                });
    }
}
