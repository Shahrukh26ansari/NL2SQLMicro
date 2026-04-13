package com.queriai.orchestrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

import java.util.List;
import java.util.Map;

/**
 * All domain models for the Orchestrator Service.
 */
public class OrchestratorModels {

    // ── Inbound request from Angular / API Gateway ────────────────────────────

    @Data
    @Builder
    @Jacksonized
    public static class QueryRequest {

        @NotBlank(message = "question must not be blank")
        private String question;

        /** AI provider selected in the UI: AUTO | OPENAI | CLAUDE | GEMINI | OLLAMA */
        @Builder.Default
        private String aiProvider = "AUTO";

        /** Database selected in the UI: MYSQL | POSTGRESQL | MONGODB */
        @NotBlank(message = "database must not be blank")
        @Pattern(regexp = "^(MYSQL|POSTGRESQL|MONGODB)$",
                 message = "database must be MYSQL, POSTGRESQL, or MONGODB")
        private String database;

        /** Optional client-supplied request ID; generated if absent */
        private String requestId;
    }

    // ── Final response returned to Angular ───────────────────────────────────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class QueryResponse {

        private String  requestId;

        /** AI mode used: LOCAL | HYBRID | CLOUD */
        private String  aiMode;

        /** Database type queried: MYSQL | POSTGRESQL | MONGODB */
        private String  dbType;

        /** Whether result came from Hazelcast cache */
        private boolean cacheHit;

        /** Result rows */
        private List<Map<String, Object>> data;

        /** Number of rows returned */
        private int     rowCount;

        /** Total execution time in milliseconds */
        private long    executionTime;

        /** Whether AI fell back from local to cloud provider */
        private boolean fallbackTriggered;

        /** Error code on failure, null on success */
        private String  errorCode;

        /** Error message on failure, null on success */
        private String  errorMessage;
    }

    // ── Internal pipeline context (flows through all pipeline steps) ─────────

    @Data
    @Builder
    public static class PipelineContext {

        // ── From inbound request ──────────────────────────────────────────────
        String originalQuestion;
        String requestedProvider;
        String requestedDatabase;
        String requestId;
        String userId;
        String clientIp;

        // ── From Gatekeeper ───────────────────────────────────────────────────
        String  normalizedQuery;
        String  aiMode;             // LOCAL | HYBRID | CLOUD
        String  resolvedProvider;   // OLLAMA | OPENAI | CLAUDE | GEMINI
        String  dbType;             // MYSQL | POSTGRESQL | MONGODB
        int     complexityScore;

        // ── From Cache check ──────────────────────────────────────────────────
        boolean cacheHit;
        String  cacheKey;

        // ── From AI Agent ─────────────────────────────────────────────────────
        String  generatedQuery;
        String  queryPlanJson;
        boolean fallbackTriggered;
        String  providerUsed;
        String  providerDisplayName;
        int     aiInputTokens;
        int     aiOutputTokens;
        long    aiLatencyMs;

        // ── From MCP Connector ────────────────────────────────────────────────
        List<Map<String, Object>> data;
        int  rowCount;
        long dbExecutionTimeMs;

        // ── Timing ────────────────────────────────────────────────────────────
        long pipelineStartMs;

        // ── Error (if any step fails) ─────────────────────────────────────────
        String errorCode;
        String errorMessage;

        // ── Helpers ───────────────────────────────────────────────────────────
        public boolean hasError() { return errorCode != null; }
        public long elapsedMs()   { return System.currentTimeMillis() - pipelineStartMs; }
    }
}
