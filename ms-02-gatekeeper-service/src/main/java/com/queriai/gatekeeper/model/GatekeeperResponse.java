package com.queriai.gatekeeper.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * Successful validation response from POST /api/gatekeeper/validate.
 *
 * The Orchestrator uses this to:
 *   1. Replace the raw query with normalizedQuery for all downstream calls
 *   2. Override/confirm the aiProvider selection based on aiMode + resolvedProvider
 *   3. Confirm the dbType is valid and normalised
 *
 * aiMode values and their meaning:
 *   LOCAL  → complexity 0–3, or explicit OLLAMA override → send to local Ollama only
 *   HYBRID → complexity 4–6 → try Ollama first, fallback to cloud on failure
 *   CLOUD  → complexity 7–10, or explicit cloud provider → send directly to cloud AI
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GatekeeperResponse {

    /** Echoed from request for correlation */
    private String requestId;

    /** Whitespace-normalised, lowercased version of the original query */
    private String normalizedQuery;

    /** Original raw query (preserved for audit trail) */
    private String originalQuery;

    /** Routing decision: LOCAL | HYBRID | CLOUD */
    private String aiMode;

    /**
     * The actual provider to use, after applying complexity and override logic.
     * Values: AUTO | OPENAI | CLAUDE | GEMINI | OLLAMA
     */
    private String resolvedProvider;

    /** The validated and normalised database type: MYSQL | POSTGRESQL | MONGODB */
    private String dbType;

    /** Complexity score 0–10 (higher = more complex query) */
    private int complexityScore;

    /** Whether the user explicitly specified a provider (vs AUTO routing) */
    private boolean providerOverridden;

    /** Milliseconds taken by the gatekeeper to validate this request */
    private long processingTimeMs;
}
