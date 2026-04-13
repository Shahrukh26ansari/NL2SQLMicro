package com.queriai.auth.kafka;

import com.queriai.auth.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * Publishes auth lifecycle events to Kafka.
 *
 * Topics:
 *   auth-events  → LOGIN_SUCCESS, LOGIN_FAILURE, LOGOUT (consumed by Audit Service)
 *   audit-logs   → same events in the standard audit format (consumed by Audit Service)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final AuthProperties                props;

    public void publishAuthEvent(String eventType, String username,
                                  String ipAddress, boolean success) {
        Map<String, Object> event = Map.of(
                "eventType",  eventType,
                "userId",     username,
                "username",   username,
                "ipAddress",  ipAddress != null ? ipAddress : "",
                "success",    success,
                "sourceService", "auth-service",
                "timestamp",  Instant.now().toString()
        );
        // Publish to both auth-events and audit-logs
        send(props.getKafka().getTopicAuthEvents(), username, event);
        send(props.getKafka().getTopicAuditLogs(),  username, event);
    }

    private void send(String topic, String key, Map<String, Object> event) {
        kafkaTemplate.send(topic, key, event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Auth event publish failed | topic={} | {}", topic, ex.getMessage());
                });
    }
}
