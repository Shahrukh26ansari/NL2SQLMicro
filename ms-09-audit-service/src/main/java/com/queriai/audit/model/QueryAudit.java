package com.queriai.audit.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "query_audit", indexes = {
    @Index(name = "idx_user_id",     columnList = "user_id"),
    @Index(name = "idx_created_at",  columnList = "created_at"),
    @Index(name = "idx_ai_provider", columnList = "ai_provider"),
    @Index(name = "idx_db_type",     columnList = "db_type"),
    @Index(name = "idx_success",     columnList = "success")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QueryAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", unique = true, length = 64)
    private String requestId;

    @Column(name = "user_id")
    private String userId;

    @Column(name = "original_question", columnDefinition = "TEXT")
    private String originalQuestion;

    @Column(name = "ai_provider", length = 32)
    private String aiProvider;

    @Column(name = "db_type", length = 32)
    private String dbType;

    @Column(name = "executed_query", columnDefinition = "TEXT")
    private String executedQuery;

    @Column(name = "success")
    private boolean success;

    @Column(name = "row_count")
    private int rowCount;

    @Column(name = "execution_time_ms")
    private long executionTimeMs;

    @Column(name = "cache_hit")
    private boolean cacheHit;

    @Column(name = "fallback_triggered")
    private boolean fallbackTriggered;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "source_service", length = 64)
    private String sourceService;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
