package com.queriai.gateway.health;

import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

/**
 * Custom health endpoint: adds Hazelcast connectivity check.
 * K8s liveness  → GET /actuator/health
 * K8s readiness → GET /actuator/health/readiness
 */
@RestController
@RequestMapping("/actuator/gateway-health")
@RequiredArgsConstructor
public class GatewayHealthController {

    private final HazelcastInstance hazelcast;

    @GetMapping
    public Mono<ResponseEntity<Map<String, Object>>> health() {
        boolean hzUp = hazelcast.getLifecycleService().isRunning();
        Map<String, Object> body = Map.of(
            "service",   "api-gateway",
            "status",    hzUp ? "UP" : "DEGRADED",
            "hazelcast", hzUp ? "UP" : "DOWN",
            "timestamp", Instant.now().toString()
        );
        return Mono.just(hzUp
            ? ResponseEntity.ok(body)
            : ResponseEntity.status(503).body(body));
    }
}
