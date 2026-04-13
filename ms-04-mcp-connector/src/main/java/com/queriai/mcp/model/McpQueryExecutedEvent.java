package com.queriai.mcp.model;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

/**
 * Kafka event emitted to topic "mcp-query-executed" after every execution.
 *
 * Consumed by:
 *   - Audit & Logging Service  → persists to audit_trail table
 *   - AI Monitoring Service    → tracks execution latency, DB type distribution
 *
 * Intentionally excludes raw result data (data rows are large + sensitive).
 * Only metadata is published.
 *
 * Schema evolution:
 *   All fields are optional except requestId, timestamp, dbType, success.
 *   Add new fields freely — consumers handle missing fields gracefully.
 */
@Data
@Builder
public class McpQueryExecutedEvent {

    // ── Correlation ────────────────────────────────────────────────────
    private String  requestId;
    private String  originalQuestion;
    private String  aiProvider;

    // ── Execution metadata ─────────────────────────────────────────────
    private String  dbType;
    private String  executedQuery;          // the actual SQL/MQL sent to DB
    private boolean success;
    private int     rowCount;
    private long    executionTimeMs;
    private boolean connectorCacheHit;

    // ── Error (null on success) ────────────────────────────────────────
    private String  errorCode;
    private String  errorMessage;

    // ── Event metadata ─────────────────────────────────────────────────
    private Instant timestamp;
    private String  serviceInstance;        // pod hostname — for debugging
}
