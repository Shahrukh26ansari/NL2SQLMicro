package com.queriai.gateway.health;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Custom Actuator HealthIndicator that reports the circuit-breaker
 * state of every downstream service registered in Resilience4j.
 *
 * Exposed at: GET /actuator/health
 *
 * Example output:
 * {
 *   "status": "UP",
 *   "components": {
 *     "gatewayCircuitBreakers": {
 *       "status": "UP",
 *       "details": {
 *         "orchestratorCB": "CLOSED",
 *         "gatekeeperCB":   "CLOSED",
 *         "mcpCB":          "OPEN"     ← shows DOWN when any CB is OPEN
 *       }
 *     }
 *   }
 * }
 *
 * Kubernetes liveness/readiness probes should check /actuator/health.
 * The pod will be restarted if this returns DOWN.
 */
@Component("gatewayCircuitBreakers")
@RequiredArgsConstructor
public class GatewayHealthIndicator implements HealthIndicator {

    private final CircuitBreakerRegistry cbRegistry;

    @Override
    public Health health() {
        Map<String, String> details = new LinkedHashMap<>();
        boolean allClosed = true;

        for (var cb : cbRegistry.getAllCircuitBreakers()) {
            String state = cb.getState().name();
            details.put(cb.getName(), state);
            if (!state.equals("CLOSED")) {
                allClosed = false;
            }
        }

        return allClosed
                ? Health.up().withDetails(details).build()
                : Health.down().withDetails(details).build();
    }
}
