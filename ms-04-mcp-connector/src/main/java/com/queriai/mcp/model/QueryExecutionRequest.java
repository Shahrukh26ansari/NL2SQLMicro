package com.queriai.mcp.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

/**
 * Full query execution request.
 *
 * The Orchestrator sends this to POST /api/mcp/execute.
 *
 * It bundles:
 *   1. The connector specification (how to reach the database)
 *   2. The query to execute (SQL or MQL — already AI-generated)
 *   3. Metadata for tracing and audit correlation
 */
@Data
@Builder
@Jacksonized
public class QueryExecutionRequest {

    /** Correlation ID from the original user request (from X-Request-Id header) */
    @NotBlank
    private String requestId;

    /** The AI-generated query string (SQL or MongoDB MQL) */
    @NotBlank
    private String query;

    /** Connection specification for the target database */
    @NotNull
    @Valid
    private ConnectorSpec connector;

    /** Original natural language question — used in Kafka audit event only */
    private String originalQuestion;

    /** Which AI provider generated this query — audit use only */
    private String aiProvider;
}
