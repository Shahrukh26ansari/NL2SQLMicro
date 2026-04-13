package com.queriai.orchestrator.health;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reports Resilience4j circuit-breaker state per downstream service.
 * Status DOWN if any FATAL service CB is OPEN (gatekeeper, ai-agent, mcp).
 * Status UP (degraded) if only non-fatal CBs are open (cache, session).
 */
@Component("downstreamServices")
@RequiredArgsConstructor
public class OrchestratorHealthIndicator implements HealthIndicator {

    private final CircuitBreakerRegistry cbRegistry;

    // Fatal CBs: pipeline cannot proceed if these are OPEN
    private static final java.util.Set<String> FATAL_CBS =
            java.util.Set.of("gatekeeper-cb", "ai-agent-cb", "mcp-cb");

    @Override
    public Health health() {
        Map<String, String> states  = new LinkedHashMap<>();
        boolean anyFatalOpen = false;

        for (var cb : cbRegistry.getAllCircuitBreakers()) {
            String state = cb.getState().name();
            states.put(cb.getName(), state);
            if (FATAL_CBS.contains(cb.getName()) &&
                    ("OPEN".equals(state) || "FORCED_OPEN".equals(state))) {
                anyFatalOpen = true;
            }
        }

        return anyFatalOpen
                ? Health.down()
                        .withDetail("reason", "A critical downstream service CB is OPEN")
                        .withDetails(states).build()
                : Health.up().withDetails(states).build();
    }
}
