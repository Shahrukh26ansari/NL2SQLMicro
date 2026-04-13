package com.queriai.monitoring.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "db_execution_metric", indexes = {
    @Index(name = "idx_dem_db_type",    columnList = "db_type"),
    @Index(name = "idx_dem_created_at", columnList = "created_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DbExecutionMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", length = 64)
    private String requestId;

    @Column(name = "db_type", nullable = false, length = 32)
    private String dbType;

    @Column(name = "success")
    private boolean success;

    @Column(name = "execution_time_ms")
    private long executionTimeMs;

    @Column(name = "row_count")
    private int rowCount;

    @Column(name = "connector_cache_hit")
    private boolean connectorCacheHit;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
