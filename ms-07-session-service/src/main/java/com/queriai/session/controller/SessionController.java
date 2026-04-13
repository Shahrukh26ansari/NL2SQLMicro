package com.queriai.session.controller;

import com.queriai.session.model.SessionDto;
import com.queriai.session.model.UserSession;
import com.queriai.session.service.SessionStoreService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Session Service REST Controller
 *
 * All routes prefixed /api/sessions (routed by API Gateway).
 * The userId is resolved from the X-User-Id header injected by the Gateway
 * after JWT validation — no auth logic in this controller.
 *
 * ─────────────────────────────────────────────────────────────────────────
 * GET    /api/sessions/me
 *   Get or create the calling user's full session.
 *   Called by: Angular UI on load, Orchestrator at request start.
 *
 * GET    /api/sessions/me/context
 *   Minimal context response (provider + db + lastQuery only).
 *   Called by: Orchestrator for fast pre-request context hydration.
 *   Lightweight — avoids deserialising the full history list.
 *
 * PUT    /api/sessions/me/preferences
 *   Update selected AI provider, database, or page size preference.
 *   Called by: Angular UI whenever the user changes a dropdown.
 *
 * POST   /api/sessions/me/history
 *   Append a query result to the session history.
 *   Called by: Orchestrator after each successful/failed query.
 *
 * DELETE /api/sessions/me
 *   Invalidate (logout) the calling user's session.
 *   Called by: Angular logout action.
 *
 * GET    /api/sessions/stats
 *   Active session count and cluster stats.
 *   Called by: Monitoring dashboards.
 *
 * Admin endpoint (internal only — Gateway enforces X-Internal-Call header):
 * DELETE /api/sessions/{userId}
 *   Force-invalidate any user's session. Used for security response.
 * ─────────────────────────────────────────────────────────────────────────
 */
@Slf4j
@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionStoreService sessionService;

    // ── GET full session ───────────────────────────────────────────────────────

    @GetMapping("/me")
    public ResponseEntity<SessionDto.SessionResponse> getMySession(
            @RequestHeader("X-User-Id") String userId) {

        UserSession session = sessionService.getOrCreate(userId);
        return ResponseEntity.ok(toResponse(session));
    }

    // ── GET minimal context (fast path for Orchestrator) ──────────────────────

    @GetMapping("/me/context")
    public ResponseEntity<SessionDto.SessionContextResponse> getContext(
            @RequestHeader("X-User-Id") String userId) {

        return sessionService.get(userId)
                .map(s -> ResponseEntity.ok(SessionDto.SessionContextResponse.builder()
                        .exists(true)
                        .selectedAiProvider(s.getSelectedAiProvider())
                        .selectedDatabase(s.getSelectedDatabase())
                        .lastQuery(s.getLastQuery())
                        .preferredPageSize(s.getPreferredPageSize())
                        .build()))
                .orElseGet(() -> ResponseEntity.ok(
                        SessionDto.SessionContextResponse.builder()
                                .exists(false)
                                .selectedAiProvider("AUTO")
                                .selectedDatabase("MYSQL")
                                .preferredPageSize(25)
                                .build()));
    }

    // ── UPDATE preferences ─────────────────────────────────────────────────────

    @PutMapping("/me/preferences")
    public ResponseEntity<SessionDto.SessionResponse> updatePreferences(
            @RequestHeader("X-User-Id") String userId,
            @RequestBody @Valid SessionDto.UpdatePreferencesRequest req) {

        UserSession updated = sessionService.updatePreferences(userId, req);
        return ResponseEntity.ok(toResponse(updated));
    }

    // ── APPEND history ─────────────────────────────────────────────────────────

    @PostMapping("/me/history")
    public ResponseEntity<Map<String, Object>> appendHistory(
            @RequestHeader("X-User-Id") String userId,
            @RequestBody @Valid SessionDto.AppendHistoryRequest req) {

        UserSession session = sessionService.appendHistory(userId, req);
        return ResponseEntity.ok(Map.of(
                "appended",    true,
                "queryCount",  session.getQueryCount(),
                "historySize", session.getQueryHistory().size()
        ));
    }

    // ── TOUCH (reset TTL) ──────────────────────────────────────────────────────

    @PostMapping("/me/touch")
    public ResponseEntity<Map<String, String>> touch(
            @RequestHeader("X-User-Id") String userId) {

        sessionService.touch(userId);
        return ResponseEntity.ok(Map.of("status", "refreshed", "userId", userId));
    }

    // ── INVALIDATE self ────────────────────────────────────────────────────────

    @DeleteMapping("/me")
    public ResponseEntity<Map<String, Object>> invalidateSelf(
            @RequestHeader("X-User-Id") String userId) {

        boolean removed = sessionService.invalidate(userId);
        return ResponseEntity.ok(Map.of(
                "invalidated", removed,
                "userId",      userId
        ));
    }

    // ── Admin: force-invalidate any user ─────────────────────────────────────

    @DeleteMapping("/{userId}")
    public ResponseEntity<Map<String, Object>> adminInvalidate(
            @PathVariable String userId) {

        log.warn("Admin session invalidation | userId={}", userId);
        boolean removed = sessionService.invalidate(userId);
        return ResponseEntity.ok(Map.of(
                "invalidated", removed,
                "userId",      userId
        ));
    }

    // ── Stats ──────────────────────────────────────────────────────────────────

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats() {
        return ResponseEntity.ok(Map.of(
                "activeSessions",     sessionService.activeSessionCount(),
                "localOwnedSessions", sessionService.localOwnedSessionCount(),
                "service",            "session-service"
        ));
    }

    // ── Mapper ────────────────────────────────────────────────────────────────

    private SessionDto.SessionResponse toResponse(UserSession s) {
        return SessionDto.SessionResponse.builder()
                .sessionId(s.getSessionId())
                .userId(s.getUserId())
                .selectedAiProvider(s.getSelectedAiProvider())
                .selectedDatabase(s.getSelectedDatabase())
                .preferredPageSize(s.getPreferredPageSize())
                .lastQuery(s.getLastQuery())
                .queryCount(s.getQueryCount())
                .createdAt(s.getCreatedAt() != null ? s.getCreatedAt().toString() : null)
                .lastActivityAt(s.getLastActivityAt() != null
                        ? s.getLastActivityAt().toString() : null)
                .queryHistory(s.getQueryHistory())
                .build();
    }
}
