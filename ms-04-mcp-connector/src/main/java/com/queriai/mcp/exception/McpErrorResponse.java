package com.queriai.mcp.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * Standardised JSON error body for all MCP Connector Service error responses.
 *
 * Matches the GatewayErrorResponse shape from the API Gateway so the
 * Angular client uses a single error model across all services.
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class McpErrorResponse {
    private String timestamp;
    private int    status;
    private String errorCode;
    private String message;
    private String path;
    @Builder.Default
    private String service = "mcp-connector-service";
}
