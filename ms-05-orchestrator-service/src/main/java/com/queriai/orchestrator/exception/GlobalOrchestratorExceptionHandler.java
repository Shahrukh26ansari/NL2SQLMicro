package com.queriai.orchestrator.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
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
public class GlobalOrchestratorExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {

        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));

        return ResponseEntity.badRequest().body(ErrorBody.builder()
                .timestamp(Instant.now().toString())
                .status(400).errorCode("VALIDATION_ERROR")
                .message("Invalid request: " + msg).path(req.getRequestURI()).build());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> handleGeneral(Exception ex, HttpServletRequest req) {
        log.error("Orchestrator unexpected error | path={}", req.getRequestURI(), ex);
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
        @Builder.Default private String service = "orchestrator-service";
    }
}
