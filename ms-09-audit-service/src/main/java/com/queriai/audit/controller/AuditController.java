package com.queriai.audit.controller;

import com.queriai.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Audit & Logging Service REST API
 *
 * GET /api/audit/queries               → paginated query history (with filters)
 * GET /api/audit/queries/{requestId}   → single record by requestId
 * GET /api/audit/errors                → system error log (with service filter)
 * GET /api/audit/sessions              → session event log (with userId filter)
 * GET /api/audit/mcp                   → MCP execution log
 * GET /api/audit/stats/summary         → aggregate stats (by provider, dbType)
 */
@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;

    @GetMapping("/queries")
    public ResponseEntity<Page<?>> queries(
            @RequestParam(defaultValue = "0")  int    page,
            @RequestParam(defaultValue = "20") int    size,
            @RequestParam(required = false)    String userId,
            @RequestParam(required = false)    String provider,
            @RequestParam(required = false)    String dbType) {
        return ResponseEntity.ok(auditService.getQueries(page, size, userId, provider, dbType));
    }

    @GetMapping("/errors")
    public ResponseEntity<Page<?>> errors(
            @RequestParam(defaultValue = "0")  int    page,
            @RequestParam(defaultValue = "20") int    size,
            @RequestParam(required = false)    String service) {
        return ResponseEntity.ok(auditService.getErrors(page, size, service));
    }

    @GetMapping("/sessions")
    public ResponseEntity<Page<?>> sessions(
            @RequestParam(defaultValue = "0")  int    page,
            @RequestParam(defaultValue = "20") int    size,
            @RequestParam(required = false)    String userId) {
        return ResponseEntity.ok(auditService.getSessions(page, size, userId));
    }

    @GetMapping("/mcp")
    public ResponseEntity<Page<?>> mcpExecutions(
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(auditService.getMcpExecutions(page, size));
    }

    @GetMapping("/stats/summary")
    public ResponseEntity<Map<String, Object>> summary(
            @RequestParam(defaultValue = "7") int lastDays) {
        return ResponseEntity.ok(auditService.getSummaryStats(lastDays));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "audit-service"));
    }
}
