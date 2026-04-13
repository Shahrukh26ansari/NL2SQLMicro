package com.queriai.orchestrator.controller;

import com.queriai.orchestrator.model.OrchestratorModels.QueryRequest;
import com.queriai.orchestrator.model.OrchestratorModels.QueryResponse;
import com.queriai.orchestrator.service.OrchestratorPipeline;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

/**
 * Orchestrator REST Controller
 *
 * Routes match what the Angular frontend (via API Gateway) expects.
 *
 * POST /api/query
 *   Main endpoint. Accepts the full query request and runs the pipeline.
 *   Input:  { "question", "aiProvider", "database", "requestId" }
 *   Output: { "requestId", "data", "rowCount", "aiMode", "dbType",
 *              "cacheHit", "executionTime", "fallbackTriggered" }
 *
 * GET /api/health
 *   Liveness probe for the orchestrator itself.
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OrchestratorController {

    private final OrchestratorPipeline pipeline;

    @PostMapping("/query")
    public ResponseEntity<QueryResponse> query(
            @RequestBody @Valid QueryRequest req,
            @RequestHeader(value = "X-User-Id",       required = false) String userId,
            @RequestHeader(value = "X-Forwarded-For", required = false) String forwardedFor,
            @RequestHeader(value = "X-Request-Id",    required = false) String requestId) {

        // Inject gateway headers if not already in the request body
        if (req.getRequestId() == null && requestId != null) {
            req.setRequestId(requestId);
        }

        String clientIp = Optional.ofNullable(forwardedFor)
                .map(f -> f.split(",")[0].trim())
                .orElse(null);

        log.info("Query | userId={} | provider={} | db={} | reqId={}",
                userId, req.getAiProvider(), req.getDatabase(), req.getRequestId());

        QueryResponse response = pipeline.execute(req, userId, clientIp);

        // Map error codes to appropriate HTTP status codes
        if (response.getErrorCode() != null) {
            int status = switch (response.getErrorCode()) {
                case "RATE_LIMIT_EXCEEDED" -> 429;
                case "SECURITY_VIOLATION"  -> 403;
                case "VALIDATION_ERROR"    -> 400;
                case "AI_PROVIDER_ERROR",
                     "DATABASE_ERROR",
                     "GATEKEEPER_ERROR"    -> 503;
                default                    -> 500;
            };
            return ResponseEntity.status(status).body(response);
        }

        return ResponseEntity.ok(response);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status",  "UP",
                "service", "orchestrator-service"
        ));
    }
}
