package com.queriai.aiagent.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.queriai.aiagent.service.AiCallOrchestrator.AiGenerationException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalAiAgentExceptionHandler {

    @ExceptionHandler(AiGenerationException.class)
    public ResponseEntity<ErrorBody> handleAiFailure(
            AiGenerationException ex, HttpServletRequest req) {

        log.warn("AI generation failed | code={} | {}", ex.getCode(), ex.getMessage());

        HttpStatus status = "AI_FAILURE".equals(ex.getCode())
                ? HttpStatus.SERVICE_UNAVAILABLE
                : HttpStatus.UNPROCESSABLE_ENTITY;

        return ResponseEntity.status(status).body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(status.value())
                .errorCode(ex.getCode())
                .message(ex.getMessage())
                .path(req.getRequestURI())
                .build());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {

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
        log.error("Unexpected AI agent error | path={}", req.getRequestURI(), ex);
        return ResponseEntity.internalServerError().body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(500).errorCode("INTERNAL_ERROR")
                .message("An unexpected error occurred in the AI agent.")
                .path(req.getRequestURI()).build());
    }

    @Data @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ErrorBody {
        private String timestamp;
        private int    status;
        private String errorCode;
        private String message;
        private String path;
        @Builder.Default private String service = "ai-agent-service";
    }
}
