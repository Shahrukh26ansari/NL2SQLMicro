package com.queriai.session.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

/**
 * All request and response DTOs for the Session Service REST API.
 */
public class SessionDto {

    // ── Update preferences request ────────────────────────────────────────────

    @Data
    @Builder
    @Jacksonized
    public static class UpdatePreferencesRequest {

        @Pattern(regexp = "^(AUTO|OPENAI|CLAUDE|GEMINI|OLLAMA)$",
                 message = "aiProvider must be AUTO, OPENAI, CLAUDE, GEMINI, or OLLAMA")
        private String selectedAiProvider;

        @Pattern(regexp = "^(MYSQL|POSTGRESQL|MONGODB)$",
                 message = "database must be MYSQL, POSTGRESQL, or MONGODB")
        private String selectedDatabase;

        @Min(10) @Max(200)
        private Integer preferredPageSize;
    }

    // ── Append history request ────────────────────────────────────────────────

    @Data
    @Builder
    @Jacksonized
    public static class AppendHistoryRequest {
        private String  requestId;
        private String  question;
        private String  aiProvider;
        private String  database;
        private boolean success;
        private int     rowCount;
        private long    executionTimeMs;
    }

    // ── Session response (what callers see) ───────────────────────────────────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SessionResponse {
        private String  sessionId;
        private String  userId;
        private String  selectedAiProvider;
        private String  selectedDatabase;
        private int     preferredPageSize;
        private String  lastQuery;
        private int     queryCount;
        private String  createdAt;
        private String  lastActivityAt;
        private java.util.List<UserSession.QueryHistoryEntry> queryHistory;
    }

    // ── Minimal context response (used by Orchestrator for fast lookup) ───────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SessionContextResponse {
        private boolean exists;
        private String  selectedAiProvider;
        private String  selectedDatabase;
        private String  lastQuery;
        private int     preferredPageSize;
    }
}
