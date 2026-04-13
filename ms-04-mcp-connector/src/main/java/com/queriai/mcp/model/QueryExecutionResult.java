package com.queriai.mcp.model;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * Result of a successful query execution.
 *
 * Returned by POST /api/mcp/execute on success.
 * Also embedded in the Kafka mcp-query-executed event.
 */
@Data
@Builder
public class QueryExecutionResult {

    /** Echoed from the request for correlation */
    private String requestId;

    /** The actual result rows */
    private List<Map<String, Object>> data;

    /** Number of rows returned (may differ from data.size() if truncated) */
    private int rowCount;

    /** Total rows matched before LIMIT — may be null if unknown */
    private Long totalMatched;

    /** Query execution time in milliseconds */
    private long executionTimeMs;

    /** The database type that was queried */
    private String dbType;

    /** Whether a Hazelcast connector cache hit occurred (connection reuse) */
    private boolean connectorCacheHit;

    /** The final SQL/MQL that was executed (after safety rewriting) */
    private String executedQuery;
}
