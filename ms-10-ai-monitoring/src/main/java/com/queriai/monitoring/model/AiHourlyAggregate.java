package com.queriai.monitoring.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "ai_hourly_aggregate",
    uniqueConstraints = @UniqueConstraint(
            name = "uq_bucket_provider_db",
            columnNames = {"hour_bucket", "ai_provider", "db_type"}),
    indexes = {
        @Index(name = "idx_aha_hour_bucket", columnList = "hour_bucket"),
        @Index(name = "idx_aha_provider",    columnList = "ai_provider")
    }
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiHourlyAggregate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hour_bucket", nullable = false)
    private Instant hourBucket;

    @Column(name = "ai_provider", nullable = false, length = 32)
    private String aiProvider;

    @Column(name = "db_type", length = 32)
    private String dbType;

    @Column(name = "total_requests")
    private int totalRequests;

    @Column(name = "successful_requests")
    private int successfulRequests;

    @Column(name = "failed_requests")
    private int failedRequests;

    @Column(name = "fallback_count")
    private int fallbackCount;

    @Column(name = "cache_hits")
    private int cacheHits;

    @Column(name = "total_input_tokens")
    private long totalInputTokens;

    @Column(name = "total_output_tokens")
    private long totalOutputTokens;

    @Column(name = "avg_latency_ms", precision = 10, scale = 2)
    private BigDecimal avgLatencyMs;

    @Column(name = "p95_latency_ms")
    private long p95LatencyMs;

    @Column(name = "max_latency_ms")
    private long maxLatencyMs;

    @Column(name = "total_cost_usd", precision = 12, scale = 6)
    private BigDecimal totalCostUsd;
}
