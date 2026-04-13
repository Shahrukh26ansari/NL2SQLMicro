package com.queriai.gateway.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * Standardised JSON error body returned by the API Gateway
 * for all 4xx / 5xx responses (auth failures, rate limits, fallbacks).
 *
 * All downstream services should return errors in the same shape
 * so the Angular client only needs one error model.
 *
 * Example JSON:
 * {
 *   "timestamp":  "2025-04-10T08:30:00Z",
 *   "status":     401,
 *   "errorCode":  "UNAUTHORIZED",
 *   "message":    "Token is expired or invalid",
 *   "path":       "/api/query",
 *   "service":    "api-gateway"   ← only present when set
 * }
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GatewayErrorResponse {
    private String timestamp;
    private int    status;
    private String errorCode;
    private String message;
    private String path;
    @Builder.Default
    private String service = "api-gateway";
}
