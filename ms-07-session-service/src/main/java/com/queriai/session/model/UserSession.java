package com.queriai.session.model;

import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Per-user session context stored in Hazelcast.
 *
 * This is the MINIMUM viable session state — only data that genuinely
 * needs to survive across requests and pod replicas is stored here.
 *
 * Design principle: Keep sessions small and cheap.
 *   - No result data (rows are large — returned in API response only)
 *   - No auth tokens (JWT is stateless — no server-side storage)
 *   - Only preference + context data that improves UX continuity
 *
 * Implements Serializable because Hazelcast serializes values
 * when replicating to backup partitions.
 *
 * QueryHistoryEntry is a nested record — lightweight, immutable.
 */
@Data
@Builder
@Jacksonized
public class UserSession implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // ── Identity ──────────────────────────────────────────────────────────
    /** User ID extracted from JWT subject claim */
    private String userId;

    /** Session ID (UUID) — assigned on first session creation */
    private String sessionId;

    // ── User preferences (persisted across browser sessions) ─────────────
    /** Last selected AI provider: AUTO | OPENAI | CLAUDE | GEMINI | OLLAMA */
    @Builder.Default
    private String selectedAiProvider = "AUTO";

    /** Last selected database type: MYSQL | POSTGRESQL | MONGODB */
    @Builder.Default
    private String selectedDatabase = "MYSQL";

    /** Preferred page size for result tables */
    @Builder.Default
    private int preferredPageSize = 25;

    // ── Current session context ───────────────────────────────────────────
    /** The last natural-language question the user submitted */
    private String lastQuery;

    /** Rolling history of recent queries (capped at maxHistoryEntries) */
    @Builder.Default
    private List<QueryHistoryEntry> queryHistory = new ArrayList<>();

    // ── Session lifecycle metadata ────────────────────────────────────────
    private Instant createdAt;
    private Instant lastActivityAt;

    /** Total queries run in this session */
    @Builder.Default
    private int queryCount = 0;

    // ── Nested types ──────────────────────────────────────────────────────

    /**
     * Lightweight history entry — just enough to populate the history panel
     * in the Angular UI without re-fetching from the Orchestrator.
     */
    @Data
    @Builder
    @Jacksonized
    public static class QueryHistoryEntry implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private String  requestId;
        private String  question;
        private String  aiProvider;
        private String  database;
        private boolean success;
        private int     rowCount;
        private long    executionTimeMs;
        private Instant timestamp;
    }
}
