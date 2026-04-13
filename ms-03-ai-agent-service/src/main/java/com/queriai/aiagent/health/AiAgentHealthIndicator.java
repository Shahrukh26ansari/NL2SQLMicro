package com.queriai.aiagent.health;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Custom health indicator for the AI Agent Service.
 *
 * Reports Resilience4j circuit-breaker state per AI provider:
 *   ollama-cb    → CLOSED | OPEN | HALF_OPEN
 *   openai-cb    → CLOSED | OPEN | HALF_OPEN
 *   anthropic-cb → CLOSED | OPEN | HALF_OPEN
 *
 * Status DOWN if ALL circuit breakers are OPEN (no AI provider available).
 * Status UP even if one or two are OPEN (degraded but functional).
 */
@Component("aiProviderCircuitBreakers")
@RequiredArgsConstructor
public class AiAgentHealthIndicator implements HealthIndicator {

    private final CircuitBreakerRegistry cbRegistry;

    @Override
    public Health health() {
        Map<String, String> cbStates   = new LinkedHashMap<>();
        int openCount  = 0;
        int totalCount = 0;

        for (var cb : cbRegistry.getAllCircuitBreakers()) {
            String state = cb.getState().name();
            cbStates.put(cb.getName(), state);
            totalCount++;
            if ("OPEN".equals(state) || "FORCED_OPEN".equals(state)) {
                openCount++;
            }
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("circuitBreakers", cbStates);
        details.put("openCount",  openCount);
        details.put("totalCount", totalCount);

        // DOWN only when ALL providers are unavailable
        boolean allOpen = totalCount > 0 && openCount == totalCount;

        return allOpen
                ? Health.down()
                        .withDetail("reason", "All AI provider circuit breakers are OPEN")
                        .withDetails(details).build()
                : Health.up().withDetails(details).build();
    }
}
