package com.queriai.mcp.config;

import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.exception.QueryExecutionException;
import com.queriai.mcp.executor.DatabaseExecutor;
import com.queriai.mcp.factory.ConnectorCreationException;
import com.queriai.mcp.kafka.KafkaEventProducer;
import com.queriai.mcp.model.*;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * McpConnectorService — Primary orchestration layer.
 *
 * Coordinates the full execution flow:
 *   1. Resolve connector from pool (cache hit) or create new (cache miss)
 *   2. Execute query via DatabaseExecutor
 *   3. Emit Kafka event (success or failure) — never blocks response
 *   4. Record Micrometer metrics (latency, error rate, cache hit rate)
 *   5. On connector failure: evict stale connector and retry once
 *
 * Error handling strategy:
 *   - ConnectorCreationException → propagate to controller (503/400)
 *   - QueryExecutionException with DB_UNREACHABLE → evict connector, retry
 *   - All other QueryExecutionExceptions → propagate immediately (no retry)
 *   - Kafka failures → logged + metered, never surface to caller
 *
 * This class has NO knowledge of HTTP — that is the controller's concern.
 * It accepts and returns domain objects only.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpConnectorService {

    private final ConnectorPoolService  connectorPool;
    private final DatabaseExecutor      executor;
    private final KafkaEventProducer    kafkaProducer;
    private final MeterRegistry         meterRegistry;

    @Value("${spring.application.name:mcp-connector-service}")
    private String serviceInstance;

    /**
     * Executes a query against the database specified in the request.
     *
     * @param request  full execution request including connector spec and query
     * @return         execution result with rows, timing, and cache metadata
     */
    public QueryExecutionResult execute(QueryExecutionRequest request) {
        long start = System.currentTimeMillis();
        ConnectorPoolService.ConnectorLookupResult lookup = null;

        try {
            // ── Step 1: Resolve or create connector ──────────────────────
            lookup = connectorPool.getOrCreate(request.getConnector());
            ManagedConnector connector = lookup.connector();

            log.info("Execute | reqId={} | dbType={} | cacheHit={}",
                    request.getRequestId(),
                    connector.getDbType(),
                    lookup.cacheHit());

            // ── Step 2: Execute query ─────────────────────────────────────
            DatabaseExecutor.ExecutionOutcome outcome;
            try {
                outcome = executor.execute(connector, request.getQuery());
            } catch (QueryExecutionException ex) {
                // On DB_UNREACHABLE, evict stale connector and retry once
                if ("DB_UNREACHABLE".equals(ex.getErrorCode())
                        || "CIRCUIT_OPEN".equals(ex.getErrorCode())) {
                    log.warn("DB unreachable — evicting connector and retrying | key={}",
                            request.getConnector().getConnectorKey());
                    connectorPool.evict(request.getConnector().getConnectorKey());

                    // Retry: create fresh connector
                    lookup = connectorPool.getOrCreate(request.getConnector());
                    outcome = executor.execute(lookup.connector(), request.getQuery());
                } else {
                    throw ex;
                }
            }

            long elapsed = System.currentTimeMillis() - start;

            // ── Step 3: Build result ──────────────────────────────────────
            QueryExecutionResult result = QueryExecutionResult.builder()
                    .requestId(request.getRequestId())
                    .data(outcome.rows())
                    .rowCount(outcome.rows().size())
                    .executionTimeMs(elapsed)
                    .dbType(connector.getDbType())
                    .connectorCacheHit(lookup.cacheHit())
                    .executedQuery(outcome.executedQuery())
                    .build();

            // ── Step 4: Emit Kafka success event (async) ──────────────────
            emitSuccessEvent(request, result);

            // ── Step 5: Record metrics ────────────────────────────────────
            recordMetrics(connector.getDbType(), elapsed, true, lookup.cacheHit());

            log.info("Execute ✓ | reqId={} | rows={} | {}ms | cacheHit={}",
                    request.getRequestId(), result.getRowCount(),
                    elapsed, lookup.cacheHit());

            return result;

        } catch (ConnectorCreationException | QueryExecutionException ex) {
            long elapsed = System.currentTimeMillis() - start;
            String dbType = request.getConnector().getDbType();

            // Emit Kafka failure event (async)
            emitFailureEvent(request, ex, elapsed);
            recordMetrics(dbType, elapsed, false, false);

            // Re-throw for the controller / exception handler to format
            throw ex;
        }
    }

    /**
     * Tests connectivity to a database without executing a query.
     * Used by GET /api/mcp/test-connection.
     */
    public boolean testConnection(ConnectorSpec spec) {
        try {
            ConnectorPoolService.ConnectorLookupResult lookup =
                    connectorPool.getOrCreate(spec);
            // Connector creation itself validates connectivity (ping in factory)
            return lookup.connector() != null;
        } catch (ConnectorCreationException ex) {
            log.warn("Connection test failed | key={} | {}", spec.getConnectorKey(), ex.getMessage());
            return false;
        }
    }

    /** Returns the number of active connectors on this pod */
    public int activeConnectorCount() {
        return connectorPool.localPoolSize();
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private void emitSuccessEvent(QueryExecutionRequest req,
                                   QueryExecutionResult result) {
        McpQueryExecutedEvent event = McpQueryExecutedEvent.builder()
                .requestId(req.getRequestId())
                .originalQuestion(req.getOriginalQuestion())
                .aiProvider(req.getAiProvider())
                .dbType(result.getDbType())
                .executedQuery(result.getExecutedQuery())
                .success(true)
                .rowCount(result.getRowCount())
                .executionTimeMs(result.getExecutionTimeMs())
                .connectorCacheHit(result.isConnectorCacheHit())
                .timestamp(Instant.now())
                .serviceInstance(serviceInstance)
                .build();

        kafkaProducer.publishQueryExecuted(event);
    }

    private void emitFailureEvent(QueryExecutionRequest req,
                                   RuntimeException ex, long elapsed) {
        String code    = ex instanceof ConnectorCreationException cce ? cce.getErrorCode()
                       : ex instanceof QueryExecutionException    qee ? qee.getErrorCode()
                       : "UNKNOWN_ERROR";

        McpQueryExecutedEvent event = McpQueryExecutedEvent.builder()
                .requestId(req.getRequestId())
                .originalQuestion(req.getOriginalQuestion())
                .aiProvider(req.getAiProvider())
                .dbType(req.getConnector().getDbType())
                .executedQuery(req.getQuery())
                .success(false)
                .rowCount(0)
                .executionTimeMs(elapsed)
                .connectorCacheHit(false)
                .errorCode(code)
                .errorMessage(ex.getMessage())
                .timestamp(Instant.now())
                .serviceInstance(serviceInstance)
                .build();

        kafkaProducer.publishQueryExecuted(event);
    }

    private void recordMetrics(String dbType, long elapsedMs,
                                boolean success, boolean cacheHit) {
        // Execution latency histogram
        Timer.builder("mcp.query.execution.time")
                .tag("db_type", dbType)
                .tag("success", String.valueOf(success))
                .register(meterRegistry)
                .record(java.time.Duration.ofMillis(elapsedMs));

        // Cache hit counter
        meterRegistry.counter("mcp.connector.cache",
                "hit", String.valueOf(cacheHit),
                "db_type", dbType).increment();

        // Error counter (only on failure)
        if (!success) {
            meterRegistry.counter("mcp.query.errors",
                    "db_type", dbType).increment();
        }
    }
}
