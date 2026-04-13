package com.queriai.aiagent.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

import java.util.List;

/**
 * Request and response models for the AI Agent Service.
 */
public class AiAgentDtos {

    // ── Inbound request ───────────────────────────────────────────────────────

    @Data
    @Builder
    @Jacksonized
    public static class AiGenerationRequest {

        /** Correlation ID (from X-Request-Id) */
        @NotBlank
        private String requestId;

        /** Normalised natural-language question (from Gatekeeper) */
        @NotBlank
        private String question;

        /** Routing decision from Gatekeeper: LOCAL | HYBRID | CLOUD */
        @NotBlank
        @Pattern(regexp = "^(LOCAL|HYBRID|CLOUD)$")
        private String aiMode;

        /** Resolved provider from Gatekeeper: OLLAMA | OPENAI | CLAUDE | GEMINI | AUTO */
        private String resolvedProvider;

        /** Target database type: MYSQL | POSTGRESQL | MONGODB */
        @NotBlank
        private String dbType;

        /**
         * Schema context for the target database.
         * Supplied by the Orchestrator from its database registry.
         * Format: "table1(col1, col2), table2(col3, col4)"
         */
        private String schemaContext;

        /**
         * Database logical name (e.g. "db_employees").
         * Included in the prompt so the AI references the correct DB.
         */
        private String databaseName;

        /** UserId for Kafka event correlation */
        private String userId;
    }

    // ── Outbound response ─────────────────────────────────────────────────────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AiGenerationResponse {

        private String requestId;

        /** The generated SQL or MQL query string */
        private String generatedQuery;

        /**
         * Query type: SQL | MQL
         * SQL for MySQL/PostgreSQL, MQL for MongoDB.
         */
        private String queryType;

        /** The target database name the AI selected */
        private String targetDatabase;

        /** Whether this was a multi-DB join query */
        private boolean multiDb;

        /**
         * For multi-DB queries: the full structured plan.
         * Null for single-DB queries (use generatedQuery instead).
         */
        private QueryPlanDto queryPlan;

        /** The AI provider actually used */
        private String providerUsed;

        /** Human-readable provider name (e.g. "Ollama (Local)", "OpenAI GPT-4o") */
        private String providerDisplayName;

        /** True if LOCAL failed and CLOUD was used as fallback */
        private boolean fallbackTriggered;

        /** AI call latency in milliseconds */
        private long latencyMs;

        /** Estimated input token count */
        private int inputTokens;

        /** Estimated output token count */
        private int outputTokens;
    }

    // ── Query plan DTO ────────────────────────────────────────────────────────

    @Data
    @Builder
    @Jacksonized
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class QueryPlanDto {

        /** "single" or "join" */
        private String type;

        /** Single-DB: the generated query */
        private String query;

        /** Single-DB: target database name */
        private String database;

        /** Single-DB: SQL or MQL */
        private String queryType;

        /** Multi-DB join: list of sub-queries */
        private List<DbQueryDto> queries;

        /** Multi-DB join: join specification */
        private JoinSpecDto join;

        @Data @Builder @Jacksonized
        public static class DbQueryDto {
            private String database;
            private String queryType;
            private String query;
            private String alias;
        }

        @Data @Builder @Jacksonized
        public static class JoinSpecDto {
            private String type;       // INNER | LEFT | RIGHT
            private String leftAlias;
            private String leftKey;
            private String rightAlias;
            private String rightKey;
        }
    }
}
