package com.queriai.gatekeeper.controller;

import com.queriai.gatekeeper.config.GatekeeperProperties;
import com.queriai.gatekeeper.model.GatekeeperRequest;
import com.queriai.gatekeeper.model.GatekeeperResponse;
import com.queriai.gatekeeper.service.GatekeeperService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * AI Gatekeeper Service REST Controller
 *
 * All routes prefixed /api/gatekeeper (as routed by the API Gateway).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * POST /api/gatekeeper/validate
 *   Primary endpoint. Runs the full validation pipeline.
 *   Input:  GatekeeperRequest { query, aiProvider, database, requestId, ... }
 *   Output: GatekeeperResponse { normalizedQuery, aiMode, resolvedProvider, ... }
 *   Called by: Orchestrator Service before every query execution
 *
 * GET /api/gatekeeper/config
 *   Returns current gatekeeper configuration (thresholds, allowed values).
 *   Useful for verifying live config after a Config Server busrefresh.
 *   Called by: Ops tooling / admin dashboards
 *
 * GET /api/gatekeeper/health
 *   Liveness endpoint (supplements /actuator/health).
 * ─────────────────────────────────────────────────────────────────────────
 *
 * Security note:
 *   These endpoints are protected by the API Gateway (JWT validated before
 *   routing). The X-User-Id header is injected by the Gateway and used
 *   here for rate-limit key resolution.
 */
@Slf4j
@RestController
@RequestMapping("/api/gatekeeper")
@RequiredArgsConstructor
public class GatekeeperController {

    private final GatekeeperService    gatekeeperService;
    private final GatekeeperProperties props;

    // ── POST /api/gatekeeper/validate ─────────────────────────────────────────

    @PostMapping("/validate")
    public ResponseEntity<GatekeeperResponse> validate(
            @RequestBody @Valid GatekeeperRequest req,
            @RequestHeader(value = "X-User-Id",       required = false) String userId,
            @RequestHeader(value = "X-Forwarded-For", required = false) String forwardedFor) {

        // Inject gateway-injected headers into the request if not already set
        if (req.getUserId() == null && userId != null) {
            req.setUserId(userId);
        }
        if (req.getClientIp() == null && forwardedFor != null) {
            req.setClientIp(forwardedFor.split(",")[0].trim());
        }

        log.info("Validate | reqId={} | userId={} | provider={} | db={}",
                req.getRequestId(), req.getUserId(),
                req.getAiProvider(), req.getDatabase());

        GatekeeperResponse response = gatekeeperService.validate(req);
        return ResponseEntity.ok(response);
    }

    // ── GET /api/gatekeeper/config ────────────────────────────────────────────

    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> config() {
        return ResponseEntity.ok(Map.of(
                "rateLimit", Map.of(
                        "capacity",            props.getRateLimit().getCapacity(),
                        "refillTokens",        props.getRateLimit().getRefillTokens(),
                        "refillPeriodMinutes", props.getRateLimit().getRefillPeriodMinutes()
                ),
                "validation", Map.of(
                        "minLength", props.getValidation().getMinLength(),
                        "maxLength", props.getValidation().getMaxLength()
                ),
                "complexity", Map.of(
                        "cloudThreshold",  props.getComplexity().getCloudThreshold(),
                        "hybridThreshold", props.getComplexity().getHybridThreshold()
                ),
                "allowedProviders", props.getAllowedProviders(),
                "allowedDatabases", props.getAllowedDatabases()
        ));
    }

    // ── GET /api/gatekeeper/health ────────────────────────────────────────────

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status",  "UP",
                "service", "gatekeeper-service"
        ));
    }
}
