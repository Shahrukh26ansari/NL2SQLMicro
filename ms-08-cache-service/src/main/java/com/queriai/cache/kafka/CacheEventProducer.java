package com.queriai.cache.kafka;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * Publishes cache hit/miss/evict events to Kafka topic "cache-events".
 *
 * Consumed by:
 *   - AI Monitoring Service → track cache hit rate per provider/dbType
 *   - Grafana dashboard     → cache efficiency visualisation
 *
 * All publishes are fire-and-forget (non-blocking).
 * Kafka failure never affects cache operation latency.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CacheEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${cache.kafka.topic-cache-events:cache-events}")
    private String topic;

    public void publishHit(String mapName, String key, String originalQuestion) {
        publish("HIT", mapName, key, originalQuestion);
    }

    public void publishMiss(String mapName, String key) {
        publish("MISS", mapName, key, null);
    }

    public void publishEvict(String mapName, String key) {
        publish("EVICT", mapName, key, null);
    }

    private void publish(String eventType, String mapName,
                         String key, String question) {
        var event = Map.of(
                "eventType",        eventType,
                "mapName",          mapName,
                "keyPrefix",        key.length() >= 8 ? key.substring(0, 8) : key,
                "originalQuestion", question != null ? question : "",
                "timestamp",        Instant.now().toString()
        );

        kafkaTemplate.send(topic, mapName + "-" + eventType.toLowerCase(), event)
                .whenComplete((r, ex) -> {
                    if (ex != null)
                        log.debug("Cache event publish failed: {}", ex.getMessage());
                });
    }
}
