package com.queriai.audit.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "mcp_execution_log", indexes = {
    @Index(name = "idx_mcp_request_id", columnList = "request_id"),
    @Index(name = "idx_mcp_db_type",    columnList = "db_type"),
    @Index(name = "idx_mcp_created_at", columnList = "created_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpExecutionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", length = 64)
    private String requestId;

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

    @Column(name = "connector_cache_hit")
    private boolean connectorCacheHit;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "service_instance", length = 128)
    private String serviceInstance;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
