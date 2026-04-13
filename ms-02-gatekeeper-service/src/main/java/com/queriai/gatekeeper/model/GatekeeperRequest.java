package com.queriai.gatekeeper.model;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;
import lombok.Data;
import lombok.extern.jackson.Jacksonized;

/**
 * Inbound request to POST /api/gatekeeper/validate.
 *
 * Sent by:
 *   - Orchestrator Service (primary caller — validates before routing)
 *   - API Gateway (optional pre-check before forwarding to Orchestrator)
 *
 * The userId and clientIp fields are injected by the API Gateway
 * as trusted headers (X-User-Id, X-Forwarded-For) and echoed here
 * for rate-limit key resolution.
 */
@Data
@Builder
@Jacksonized
public class GatekeeperRequest {

    /** The raw natural-language query from the user */
    @NotBlank(message = "query must not be blank")
    private String query;

    /**
     * Requested AI provider. Must be one of:
     * AUTO | OPENAI | CLAUDE | GEMINI | OLLAMA
     * Defaults to AUTO if null.
     */
    private String aiProvider;

    /**
     * Target database type. Must be one of:
     * MYSQL | POSTGRESQL | MONGODB
     */
    @NotBlank(message = "database must not be blank")
    private String database;

    /** Correlation ID from the original HTTP request (X-Request-Id header) */
    private String requestId;

    /** UserId from validated JWT (injected by API Gateway as X-User-Id) */
    private String userId;

    /** Client IP (from X-Forwarded-For, used as rate-limit fallback key) */
    private String clientIp;
}
