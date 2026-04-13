package com.queriai.audit.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "system_error_log", indexes = {
    @Index(name = "idx_error_code",     columnList = "error_code"),
    @Index(name = "idx_source_service", columnList = "source_service"),
    @Index(name = "idx_err_created_at", columnList = "created_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemErrorLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", length = 64)
    private String requestId;

    @Column(name = "error_code", length = 64, nullable = false)
    private String errorCode;

    @Column(name = "message", columnDefinition = "TEXT")
    private String message;

    @Column(name = "source_service", length = 64)
    private String sourceService;

    @Column(name = "stack_trace", columnDefinition = "MEDIUMTEXT")
    private String stackTrace;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
