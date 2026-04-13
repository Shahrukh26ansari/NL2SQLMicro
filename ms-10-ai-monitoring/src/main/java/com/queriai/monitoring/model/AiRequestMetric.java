package com.queriai.monitoring.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "ai_request_metric", indexes = {
    @Index(name = "idx_arm_request_id", columnList = "request_id"),
    @Index(name = "idx_arm_provider",   columnList = "ai_provider"),
    @Index(name = "idx_arm_created_at", columnList = "created_at"),
    @Index(name = "idx_arm_success",    columnList = "success"),
    @Index(name = "idx_arm_db_type",    columnList = "db_type")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiRequestMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", unique = true, length = 64)
    private String requestId;

    @Column(name = "ai_provider", nullable = false, length = 32)
    private String aiProvider;

    @Column(name = "model_name", length = 64)
    private String modelName;

    @Column(name = "original_question", columnDefinition = "TEXT")
    private String originalQuestion;

    @Column(name = "db_type", length = 32)
    private String dbType;

    @Column(name = "input_tokens")
    private int inputTokens;

    @Column(name = "output_tokens")
    private int outputTokens;

    @Column(name = "total_tokens")
    private int totalTokens;

    @Column(name = "latency_ms")
    private long latencyMs;

    @Column(name = "success")
    private boolean success;

    @Column(name = "fallback_triggered")
    private boolean fallbackTriggered;

    @Column(name = "cache_hit")
    private boolean cacheHit;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "estimated_cost_usd", precision = 10, scale = 6)
    private BigDecimal estimatedCostUsd;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
