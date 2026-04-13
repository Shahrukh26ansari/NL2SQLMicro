package com.queriai.mcp.health;

import com.queriai.mcp.config.ConnectorPoolService;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Custom Actuator HealthIndicator for the MCP Connector Service.
 *
 * Reported at: GET /actuator/health
 *
 * Reports:
 *   - Active connector count (connectors currently pooled on this pod)
 *   - Circuit breaker states (mysql-cb, postgres-cb, mongodb-cb)
 *   - Overall health: DOWN if any CB is OPEN
 *
 * Used by Kubernetes readinessProbe — pod is removed from Service endpoints
 * when this returns DOWN (preventing routing to a pod with no DB access).
 *
 * Example output:
 * {
 *   "status": "UP",
 *   "components": {
 *     "mcpConnectorPool": {
 *       "status": "UP",
 *       "details": {
 *         "activeConnectors": 3,
 *         "circuitBreakers": {
 *           "mysql-cb":    "CLOSED",
 *           "postgres-cb": "CLOSED",
 *           "mongodb-cb":  "HALF_OPEN"
 *         }
 *       }
 *     }
 *   }
 * }
 */
@Component("mcpConnectorPool")
@RequiredArgsConstructor
public class McpHealthIndicator implements HealthIndicator {

    private final ConnectorPoolService  connectorPool;
    private final CircuitBreakerRegistry cbRegistry;

    @Override
    public Health health() {
        Map<String, String> cbStates = new LinkedHashMap<>();
        boolean anyOpen = false;

        for (var cb : cbRegistry.getAllCircuitBreakers()) {
            String state = cb.getState().name();
            cbStates.put(cb.getName(), state);
            if ("OPEN".equals(state) || "FORCED_OPEN".equals(state)) {
                anyOpen = true;
            }
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("activeConnectors", connectorPool.localPoolSize());
        details.put("circuitBreakers",  cbStates);

        return anyOpen
                ? Health.down().withDetails(details).build()
                : Health.up().withDetails(details).build();
    }
}
