package com.queriai.gatekeeper.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.stream.Collectors;

/**
 * Global exception handler — maps all GatekeeperExceptions to the
 * standard error response shape.
 */
@Slf4j
@RestControllerAdvice
public class GlobalGatekeeperExceptionHandler {

    @ExceptionHandler(GatekeeperException.class)
    public ResponseEntity<GatekeeperErrorResponse> handleGatekeeper(
            GatekeeperException ex,
            HttpServletRequest req,
            HttpServletResponse res) {

        log.warn("Gatekeeper rejection | code={} | path={} | msg={}",
                ex.getErrorCode(), req.getRequestURI(), ex.getMessage());

        // Set Retry-After header for rate limit responses
        if (ex.getRetryAfterSeconds() != null) {
            res.setHeader("Retry-After", ex.getRetryAfterSeconds().toString());
        }

        return ResponseEntity
                .status(ex.getHttpStatus())
                .body(GatekeeperErrorResponse.builder()
                        .timestamp(Instant.now().toString())
                        .status(ex.getHttpStatus().value())
                        .errorCode(ex.getErrorCode())
                        .message(ex.getMessage())
                        .path(req.getRequestURI())
                        .retryAfterSeconds(ex.getRetryAfterSeconds())
                        .build());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<GatekeeperErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {

        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));

        return ResponseEntity.badRequest().body(GatekeeperErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(400)
                .errorCode("VALIDATION_ERROR")
                .message("Invalid request: " + details)
                .path(req.getRequestURI())
                .build());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<GatekeeperErrorResponse> handleGeneral(
            Exception ex, HttpServletRequest req) {

        log.error("Unexpected gatekeeper error | path={}", req.getRequestURI(), ex);

        return ResponseEntity.internalServerError().body(GatekeeperErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(500)
                .errorCode("INTERNAL_ERROR")
                .message("An unexpected error occurred in the gatekeeper.")
                .path(req.getRequestURI())
                .build());
    }

    // ── Error response DTO ────────────────────────────────────────────────────

    @Data
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GatekeeperErrorResponse {
        private String  timestamp;
        private int     status;
        private String  errorCode;
        private String  message;
        private String  path;
        private Long    retryAfterSeconds;
        @Builder.Default
        private String  service = "gatekeeper-service";
    }
}
