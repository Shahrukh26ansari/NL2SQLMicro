package com.queriai.monitoring.controller;

import com.queriai.monitoring.service.CostCalculator;
import com.queriai.monitoring.service.MonitoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * AI Monitoring Service REST API — single controller for all /api/metrics endpoints.
 *
 * All time-window parameters use "lastHours" (integer hours):
 *   ?lastHours=24  → last 24 hours (default for most endpoints)
 *   ?lastHours=168 → last 7 days
 *   ?lastHours=720 → last 30 days
 *
 * Endpoints:
 *   GET /api/metrics/usage          → token usage by provider
 *   GET /api/metrics/usage/hourly   → hourly time-series token usage
 *   GET /api/metrics/cost           → cost summary with price table
 *   GET /api/metrics/performance    → AI latency + DB query performance
 *   GET /api/metrics/errors         → error rates + fallback rates
 *   GET /api/metrics/summary        → all-in-one dashboard response
 *   GET /api/metrics/pricing        → current per-token prices (live, @RefreshScope)
 *   GET /api/metrics/health         → liveness check
 */
@RestController
@RequestMapping("/api/metrics")
@RequiredArgsConstructor
public class MonitoringController {

    private final MonitoringService monitoringService;
    private final CostCalculator    costCalculator;

    // ── Token usage ───────────────────────────────────────────────────────────

    @GetMapping("/usage")
    public ResponseEntity<List<Map<String, Object>>> usage(
            @RequestParam(defaultValue = "24") int lastHours) {
        return ResponseEntity.ok(monitoringService.getTokenUsage(lastHours));
    }

    @GetMapping("/usage/hourly")
    public ResponseEntity<List<Map<String, Object>>> hourlyUsage(
            @RequestParam(defaultValue = "48") int lastHours) {
        return ResponseEntity.ok(monitoringService.getHourlyUsage(lastHours));
    }

    // ── Cost ──────────────────────────────────────────────────────────────────

    @GetMapping("/cost")
    public ResponseEntity<Map<String, Object>> cost(
            @RequestParam(defaultValue = "720") int lastHours) {
        return ResponseEntity.ok(monitoringService.getCostSummary(lastHours));
    }

    // ── Performance ───────────────────────────────────────────────────────────

    @GetMapping("/performance")
    public ResponseEntity<Map<String, Object>> performance(
            @RequestParam(defaultValue = "24") int lastHours) {
        return ResponseEntity.ok(monitoringService.getPerformance(lastHours));
    }

    // ── Error rates ───────────────────────────────────────────────────────────

    @GetMapping("/errors")
    public ResponseEntity<Map<String, Object>> errors(
            @RequestParam(defaultValue = "24") int lastHours) {
        return ResponseEntity.ok(monitoringService.getErrorRates(lastHours));
    }

    // ── Summary ───────────────────────────────────────────────────────────────

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(
            @RequestParam(defaultValue = "24") int lastHours) {
        return ResponseEntity.ok(monitoringService.getDashboardSummary(lastHours));
    }

    // ── Live pricing (reads @RefreshScope CostCalculator) ────────────────────

    @GetMapping("/pricing")
    public ResponseEntity<Map<String, Object>> pricing() {
        return ResponseEntity.ok(Map.of(
                "pricesPer1kTokens", Map.of(
                        "OPENAI",  costCalculator.priceFor("OPENAI"),
                        "CLAUDE",  costCalculator.priceFor("CLAUDE"),
                        "GEMINI",  costCalculator.priceFor("GEMINI"),
                        "OLLAMA",  costCalculator.priceFor("OLLAMA"),
                        "AUTO",    costCalculator.priceFor("AUTO")
                ),
                "currency", "USD",
                "note", "Estimates only. Actual billing may differ (caching, batch pricing, etc)."
        ));
    }

    // ── Health ────────────────────────────────────────────────────────────────

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "ai-monitoring-service"));
    }
}
