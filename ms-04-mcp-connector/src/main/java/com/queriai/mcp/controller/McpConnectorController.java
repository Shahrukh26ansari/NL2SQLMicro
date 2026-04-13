package com.queriai.mcp.controller;

import com.queriai.mcp.config.ConnectorPoolService;
import com.queriai.mcp.config.McpConnectorService;
import com.queriai.mcp.factory.ConnectorFactoryRouter;
import com.queriai.mcp.model.ConnectorSpec;
import com.queriai.mcp.model.QueryExecutionRequest;
import com.queriai.mcp.model.QueryExecutionResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST Controller — MCP Connector Service
 *
 * All routes are prefixed /api/mcp (as routed by the API Gateway).
 *
 * Endpoints:
 * ─────────────────────────────────────────────────────────────────────────
 * POST /api/mcp/execute
 *   Execute a query against a dynamically-specified database.
 *   Called by: Orchestrator Service
 *   Body: QueryExecutionRequest (connector spec + query + metadata)
 *
 * POST /api/mcp/test-connection
 *   Test connectivity for a connector spec without executing a query.
 *   Called by: UI (database selector validation), Orchestrator health checks
 *   Body: ConnectorSpec
 *
 * DELETE /api/mcp/connectors/{key}
 *   Evict a specific connector from the pool (e.g. after credential rotation).
 *   Called by: Ops tooling / admin endpoints
 *   Header: X-Internal-Call: true (enforced by Gateway route predicate)
 *
 * GET /api/mcp/supported-databases
 *   Returns the list of supported database types.
 *   Called by: Angular UI (populates the database dropdown)
 *
 * GET /api/mcp/pool/stats
 *   Returns connector pool statistics (active count, etc.)
 *   Called by: Monitoring dashboards
 *
 * GET /api/mcp/health
 *   Liveness endpoint (in addition to /actuator/health).
 * ─────────────────────────────────────────────────────────────────────────
 *
 * SECURITY:
 *   All routes are authenticated by the API Gateway (JWT validated before
 *   requests reach this service). The X-User-Id header is available if needed.
 *   No auth logic here — single responsibility principle.
 */
@Slf4j
@RestController
@RequestMapping("/api/mcp")
@RequiredArgsConstructor
public class McpConnectorController {

    private final McpConnectorService  mcpService;
    private final ConnectorFactoryRouter factoryRouter;
    private final ConnectorPoolService connectorPool;

    // ── POST /api/mcp/execute ─────────────────────────────────────────────────

    /**
     * Main execution endpoint.
     * Accepts a full QueryExecutionRequest and returns typed result rows.
     *
     * Response codes:
     *   200 OK                   → query succeeded
     *   400 BAD_REQUEST          → invalid request (missing fields, bad dbType)
     *   422 UNPROCESSABLE_ENTITY → SQL validation failure (injection, schema mismatch)
     *   503 SERVICE_UNAVAILABLE  → DB unreachable or circuit breaker open
     */
    @PostMapping("/execute")
    public ResponseEntity<QueryExecutionResult> execute(
            @RequestBody @Valid QueryExecutionRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {

        log.info("Execute request | reqId={} | dbType={} | userId={}",
                request.getRequestId(),
                request.getConnector().getDbType(),
                userId);

        QueryExecutionResult result = mcpService.execute(request);
        return ResponseEntity.ok(result);
    }

    // ── POST /api/mcp/test-connection ─────────────────────────────────────────

    /**
     * Tests connectivity for a connector spec.
     * Does NOT execute any query — only validates the connection can be established.
     *
     * Response:
     *   200 { "connected": true,  "message": "Connection successful" }
     *   200 { "connected": false, "message": "Connection failed" }
     *   400 BAD_REQUEST → invalid spec
     */
    @PostMapping("/test-connection")
    public ResponseEntity<Map<String, Object>> testConnection(
            @RequestBody @Valid ConnectorSpec spec) {

        log.info("Test connection | key={} | dbType={}", spec.getConnectorKey(), spec.getDbType());

        boolean connected = mcpService.testConnection(spec);

        return ResponseEntity.ok(Map.of(
                "connected",    connected,
                "connectorKey", spec.getConnectorKey(),
                "dbType",       spec.getDbType(),
                "message",      connected ? "Connection successful" : "Connection failed"
        ));
    }

    // ── DELETE /api/mcp/connectors/{key} ─────────────────────────────────────

    /**
     * Evicts a connector from the pool by its key.
     * Useful after credential rotation or when a DB has been decommissioned.
     *
     * This endpoint should be protected by network policy (internal-only).
     * The Gateway route predicate enforces Header=X-Internal-Call: true.
     */
    @DeleteMapping("/connectors/{key}")
    public ResponseEntity<Map<String, String>> evictConnector(
            @PathVariable String key) {

        log.info("Evicting connector via API | key={}", key);
        connectorPool.evict(key);

        return ResponseEntity.ok(Map.of(
                "message",      "Connector evicted",
                "connectorKey", key
        ));
    }

    // ── GET /api/mcp/supported-databases ─────────────────────────────────────

    /**
     * Returns the list of database types supported by this MCP service instance.
     * Used by the Angular UI to populate the database type selector.
     *
     * Response example:
     * {
     *   "supportedDatabases": ["MYSQL", "POSTGRESQL", "MONGODB"],
     *   "count": 3
     * }
     */
    @GetMapping("/supported-databases")
    public ResponseEntity<Map<String, Object>> supportedDatabases() {
        var types = factoryRouter.supportedTypes();
        return ResponseEntity.ok(Map.of(
                "supportedDatabases", types,
                "count",              types.size()
        ));
    }

    // ── GET /api/mcp/pool/stats ───────────────────────────────────────────────

    /**
     * Returns connector pool statistics for this pod.
     * Used by Grafana dashboards / operational monitoring.
     */
    @GetMapping("/pool/stats")
    public ResponseEntity<Map<String, Object>> poolStats() {
        return ResponseEntity.ok(Map.of(
                "activeConnectors", connectorPool.localPoolSize(),
                "service",          "mcp-connector-service"
        ));
    }

    // ── GET /api/mcp/health ───────────────────────────────────────────────────

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status",  "UP",
                "service", "mcp-connector-service"
        ));
    }
}
