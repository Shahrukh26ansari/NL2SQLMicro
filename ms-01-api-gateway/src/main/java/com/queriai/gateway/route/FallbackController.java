package com.queriai.gateway.route;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

/**
 * Circuit-breaker fallback controller.
 *
 * When a downstream service trips its circuit breaker, Spring Cloud Gateway
 * forwards the request here. Returns structured JSON 503 — never a raw error.
 * Each service has a dedicated endpoint for targeted client messages.
 */
@Slf4j
@RestController
@RequestMapping("/fallback")
public class FallbackController {

    @RequestMapping("/orchestrator")
    public Mono<ResponseEntity<Map<String, Object>>> orchestratorFallback(ServerWebExchange ex) {
        log.warn("Circuit OPEN: orchestrator-service");
        return fallback("orchestrator-service",
            "The query processing service is temporarily unavailable. Please retry in a moment.");
    }

    @RequestMapping("/gatekeeper")
    public Mono<ResponseEntity<Map<String, Object>>> gatekeeperFallback(ServerWebExchange ex) {
        log.warn("Circuit OPEN: gatekeeper-service");
        return fallback("gatekeeper-service",
            "The security validation service is temporarily unavailable.");
    }

    @RequestMapping("/mcp")
    public Mono<ResponseEntity<Map<String, Object>>> mcpFallback(ServerWebExchange ex) {
        log.warn("Circuit OPEN: mcp-connector-service");
        return fallback("mcp-connector-service",
            "The database connector service is temporarily unavailable.");
    }

    @RequestMapping("/monitoring")
    public Mono<ResponseEntity<Map<String, Object>>> monitoringFallback(ServerWebExchange ex) {
        log.warn("Circuit OPEN: ai-monitoring-service");
        return fallback("ai-monitoring-service", "Monitoring service is temporarily unavailable.");
    }

    @RequestMapping("/auth")
    public Mono<ResponseEntity<Map<String, Object>>> authFallback(ServerWebExchange ex) {
        log.warn("Circuit OPEN: auth-service");
        return fallback("auth-service",
            "Authentication service is temporarily unavailable. Please try again shortly.");
    }

    private Mono<ResponseEntity<Map<String, Object>>> fallback(String service, String message) {
        Map<String, Object> body = Map.of(
            "errorCode",  "SERVICE_UNAVAILABLE",
            "service",    service,
            "message",    message,
            "timestamp",  Instant.now().toString(),
            "retryAfter", 10
        );
        return Mono.just(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body));
    }
}
