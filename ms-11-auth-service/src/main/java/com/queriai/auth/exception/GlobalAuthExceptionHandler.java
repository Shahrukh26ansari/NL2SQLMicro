package com.queriai.auth.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.queriai.auth.service.AuthService.AuthException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalAuthExceptionHandler {

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ErrorBody> handleAuth(AuthException ex, HttpServletRequest req) {
        log.warn("Auth error | code={} | status={} | {}", ex.getErrorCode(), ex.getHttpStatus(), ex.getMessage());
        return ResponseEntity.status(ex.getHttpStatus()).body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(ex.getHttpStatus())
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .path(req.getRequestURI()).build());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorBody> handleAuthentication(AuthenticationException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(401).errorCode("UNAUTHORIZED")
                .message("Authentication required.")
                .path(req.getRequestURI()).build());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorBody> handleAccessDenied(AccessDeniedException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(403).errorCode("FORBIDDEN")
                .message("You do not have permission to access this resource.")
                .path(req.getRequestURI()).build());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(400).errorCode("VALIDATION_ERROR")
                .message(msg).path(req.getRequestURI()).build());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> handleGeneral(Exception ex, HttpServletRequest req) {
        log.error("Unexpected auth service error | path={}", req.getRequestURI(), ex);
        return ResponseEntity.internalServerError().body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(500).errorCode("INTERNAL_ERROR")
                .message("An unexpected error occurred.")
                .path(req.getRequestURI()).build());
    }

    @Data @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ErrorBody {
        private String timestamp;
        private int    status;
        private String errorCode;
        private String message;
        private String path;
        @Builder.Default private String service = "auth-service";
    }
}
