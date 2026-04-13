package com.queriai.mcp.exception;

import com.queriai.mcp.factory.ConnectorCreationException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.stream.Collectors;

/**
 * Global exception handler for the MCP Connector Service.
 *
 * Catches all exceptions thrown by controllers and service layers,
 * returning a consistent McpErrorResponse JSON body.
 *
 * Exception hierarchy handled:
 *   ConnectorCreationException → 503 SERVICE_UNAVAILABLE
 *     (DB host unreachable, bad credentials, missing spec fields)
 *
 *   QueryExecutionException    → 422 UNPROCESSABLE_ENTITY
 *     (Validation failures, SQL injection detected, schema mismatch)
 *     or 503 (circuit open, DB unreachable during execution)
 *
 *   MethodArgumentNotValidException → 400 BAD_REQUEST
 *     (Bean validation on @Valid request bodies)
 *
 *   RuntimeException / Exception → 500 INTERNAL_SERVER_ERROR
 *     (Catch-all)
 */
@Slf4j
@RestControllerAdvice
public class GlobalMcpExceptionHandler {

    @ExceptionHandler(ConnectorCreationException.class)
    public ResponseEntity<McpErrorResponse> handleConnectorCreation(
            ConnectorCreationException ex, HttpServletRequest req) {

        log.warn("Connector creation failed | code={} | dbType={} | {}",
                ex.getErrorCode(), ex.getDbType(), ex.getMessage());

        HttpStatus status = "INVALID_SPEC".equals(ex.getErrorCode())
                ? HttpStatus.BAD_REQUEST
                : HttpStatus.SERVICE_UNAVAILABLE;

        return ResponseEntity.status(status).body(McpErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(status.value())
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .path(req.getRequestURI())
                .build());
    }

    @ExceptionHandler(QueryExecutionException.class)
    public ResponseEntity<McpErrorResponse> handleQueryExecution(
            QueryExecutionException ex, HttpServletRequest req) {

        log.warn("Query execution failed | code={} | {}", ex.getErrorCode(), ex.getMessage());

        // Circuit open and unreachable = 503; validation failures = 422
        boolean isServiceError = ex.getErrorCode().equals("CIRCUIT_OPEN")
                || ex.getErrorCode().equals("DB_UNREACHABLE")
                || ex.getErrorCode().equals("QUERY_TIMEOUT");

        HttpStatus status = isServiceError
                ? HttpStatus.SERVICE_UNAVAILABLE
                : HttpStatus.UNPROCESSABLE_ENTITY;

        return ResponseEntity.status(status).body(McpErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(status.value())
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .path(req.getRequestURI())
                .build());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<McpErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {

        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));

        log.warn("Request validation failed | {}", details);

        return ResponseEntity.badRequest().body(McpErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(HttpStatus.BAD_REQUEST.value())
                .errorCode("VALIDATION_ERROR")
                .message("Invalid request: " + details)
                .path(req.getRequestURI())
                .build());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<McpErrorResponse> handleGeneral(
            Exception ex, HttpServletRequest req) {

        log.error("Unexpected error in MCP service | path={}", req.getRequestURI(), ex);

        return ResponseEntity.internalServerError().body(McpErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(HttpStatus.INTERNAL_SERVER_ERROR.value())
                .errorCode("INTERNAL_ERROR")
                .message("An unexpected error occurred. Please try again.")
                .path(req.getRequestURI())
                .build());
    }
}
