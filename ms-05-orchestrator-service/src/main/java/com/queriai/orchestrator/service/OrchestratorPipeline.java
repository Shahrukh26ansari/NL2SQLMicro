package com.queriai.orchestrator.service;

import com.queriai.orchestrator.client.ServiceClients.*;
import com.queriai.orchestrator.config.OrchestratorProperties;
import com.queriai.orchestrator.kafka.OrchestratorEventProducer;
import com.queriai.orchestrator.model.OrchestratorModels.*;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OrchestratorPipeline — implements the strict 8-step execution order.
 *
 * ┌─────────────────────────────────────────────────────────────────────┐
 * │ Step 1  GATEKEEPER    Validate + normalise + rate-limit (FATAL)     │
 * │ Step 2  SESSION       Touch TTL, read preferences (NON-FATAL)       │
 * │ Step 3  CACHE CHECK   SHA-256 key lookup (NON-FATAL)                │
 * │ ── CACHE HIT → skip steps 4-7, jump to step 8 ──────────────────── │
 * │ Step 4  AI AGENT      Generate SQL/MQL (FATAL)                      │
 * │ Step 5  MCP CONNECTOR Execute query against database (FATAL)        │
 * │ Step 6  CACHE STORE   Store result in Hazelcast (NON-FATAL)         │
 * │ Step 7  SESSION HIST  Append to session history (NON-FATAL)         │
 * │ Step 8  RESPONSE      Build QueryResponse                           │
 * └─────────────────────────────────────────────────────────────────────┘
 *
 * FATAL steps: failure → pipeline stops, error response returned
 * NON-FATAL:   failure → logged, pipeline continues with degraded state
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrchestratorPipeline {

    private final GatekeeperClient     gatekeeperClient;
    private final AiAgentClient        aiAgentClient;
    private final McpConnectorClient   mcpClient;
    private final CacheServiceClient   cacheClient;
    private final SessionServiceClient sessionClient;
    private final OrchestratorProperties props;
    private final OrchestratorEventProducer eventProducer;
    private final MeterRegistry        meterRegistry;

    /**
     * Executes the full pipeline for the given request.
     * Returns a QueryResponse — never throws (all exceptions are caught
     * and mapped to error responses).
     */
    public QueryResponse execute(QueryRequest req, String userId, String clientIp) {

        // Initialise pipeline context
        PipelineContext ctx = PipelineContext.builder()
                .originalQuestion(req.getQuestion())
                .requestedProvider(req.getAiProvider() != null ? req.getAiProvider() : "AUTO")
                .requestedDatabase(req.getDatabase())
                .requestId(req.getRequestId() != null
                        ? req.getRequestId() : UUID.randomUUID().toString())
                .userId(userId)
                .clientIp(clientIp)
                .pipelineStartMs(System.currentTimeMillis())
                .build();

        log.info("Pipeline START | reqId={} | userId={} | provider={} | db={}",
                ctx.getRequestId(), userId, ctx.getRequestedProvider(), ctx.getRequestedDatabase());

        try {
            // ── Step 1: Gatekeeper ────────────────────────────────────────────
            if (props.isGatekeeperEnabled()) {
                stepGatekeeper(ctx);
                if (ctx.hasError()) return buildErrorResponse(ctx);
            } else {
                // Inline fallback when Gatekeeper is disabled (dev mode)
                ctx.setNormalizedQuery(req.getQuestion().trim().toLowerCase());
                ctx.setAiMode("AUTO");
                ctx.setResolvedProvider(ctx.getRequestedProvider());
                ctx.setDbType(req.getDatabase().toUpperCase());
                ctx.setComplexityScore(0);
            }

            // ── Step 2: Session (non-fatal) ───────────────────────────────────
            stepSession(ctx);

            // ── Step 3: Cache Check (non-fatal) ──────────────────────────────
            stepCacheCheck(ctx);

            if (ctx.isCacheHit()) {
                log.info("Pipeline CACHE HIT | reqId={}", ctx.getRequestId());
                meterRegistry.counter("orchestrator.pipeline", "result", "cache_hit").increment();
                return buildSuccessResponse(ctx);
            }

            // ── Step 4: AI Agent ──────────────────────────────────────────────
            stepAiAgent(ctx);
            if (ctx.hasError()) return buildErrorResponse(ctx);

            // ── Step 5: MCP Connector ─────────────────────────────────────────
            stepMcpConnector(ctx);
            if (ctx.hasError()) return buildErrorResponse(ctx);

            // ── Step 6: Cache Store (non-fatal) ──────────────────────────────
            stepCacheStore(ctx);

            // ── Step 7: Session History (non-fatal) ──────────────────────────
            if (props.isSessionHistoryEnabled()) {
                stepSessionHistory(ctx, true);
            }

            // ── Step 8: Build final response ──────────────────────────────────
            meterRegistry.counter("orchestrator.pipeline", "result", "success").increment();
            meterRegistry.summary("orchestrator.pipeline.duration.ms")
                    .record(ctx.elapsedMs());
            log.info("Pipeline SUCCESS | reqId={} | rows={} | total={}ms",
                    ctx.getRequestId(), ctx.getRowCount(), ctx.elapsedMs());

            return buildSuccessResponse(ctx);

        } catch (Exception ex) {
            log.error("Pipeline unexpected error | reqId={}", ctx.getRequestId(), ex);
            meterRegistry.counter("orchestrator.pipeline", "result", "error").increment();
            eventProducer.publishAuditLog(ctx, false, "INTERNAL_ERROR");
            return QueryResponse.builder()
                    .requestId(ctx.getRequestId())
                    .errorCode("INTERNAL_ERROR")
                    .errorMessage("An unexpected error occurred. Please try again.")
                    .build();
        }
    }

    // ── Pipeline steps ────────────────────────────────────────────────────────

    private void stepGatekeeper(PipelineContext ctx) {
        Map<String, Object> req = new HashMap<>();
        req.put("query",      ctx.getOriginalQuestion());
        req.put("aiProvider", ctx.getRequestedProvider());
        req.put("database",   ctx.getRequestedDatabase());
        req.put("requestId",  ctx.getRequestId());
        req.put("userId",     ctx.getUserId());
        req.put("clientIp",   ctx.getClientIp());

        try {
            Map<String, Object> resp = gatekeeperClient.validate(req);
            ctx.setNormalizedQuery(str(resp, "normalizedQuery"));
            ctx.setAiMode(str(resp, "aiMode"));
            ctx.setResolvedProvider(str(resp, "resolvedProvider"));
            ctx.setDbType(str(resp, "dbType"));
            ctx.setComplexityScore(intVal(resp, "complexityScore"));
            log.debug("Gatekeeper ✓ | aiMode={} | provider={} | db={}",
                    ctx.getAiMode(), ctx.getResolvedProvider(), ctx.getDbType());
        } catch (ServiceCallException ex) {
            log.warn("Gatekeeper rejected | status={} | {}", ex.getStatusCode(), ex.getMessage());
            // Map HTTP status to error code
            String code = ex.getStatusCode() == 429 ? "RATE_LIMIT_EXCEEDED"
                        : ex.getStatusCode() == 403 ? "SECURITY_VIOLATION"
                        : ex.getStatusCode() == 400 ? "VALIDATION_ERROR"
                        : "GATEKEEPER_ERROR";
            ctx.setErrorCode(code);
            ctx.setErrorMessage(ex.getMessage());
        }
    }

    private void stepSession(PipelineContext ctx) {
        if (ctx.getUserId() == null) return;
        try {
            sessionClient.touch(ctx.getUserId());
        } catch (Exception ex) {
            log.debug("Session touch skipped: {}", ex.getMessage());
        }
    }

    private void stepCacheCheck(PipelineContext ctx) {
        Map<String, Object> req = new HashMap<>();
        req.put("question",   ctx.getNormalizedQuery());
        req.put("cacheType",  "QUERY_RESULT");
        req.put("aiProvider", ctx.getResolvedProvider());
        req.put("dbType",     ctx.getDbType());

        Map<String, Object> resp = cacheClient.lookup(req);
        boolean hit = bool(resp, "hit");
        ctx.setCacheHit(hit);

        if (hit) {
            ctx.setCacheKey(str(resp, "key"));
            Object payload = resp.get("payload");
            if (payload instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> rows = (List<Map<String, Object>>) list;
                ctx.setData(rows);
                ctx.setRowCount(rows.size());
            }
        }
    }

    private void stepAiAgent(PipelineContext ctx) {
        Map<String, Object> req = new HashMap<>();
        req.put("requestId",        ctx.getRequestId());
        req.put("question",         ctx.getNormalizedQuery());
        req.put("aiMode",           ctx.getAiMode());
        req.put("resolvedProvider", ctx.getResolvedProvider());
        req.put("dbType",           ctx.getDbType());
        req.put("schemaContext",    props.schemaFor(ctx.getDbType()));
        req.put("databaseName",     props.dbNameFor(ctx.getDbType()));
        req.put("userId",           ctx.getUserId());

        try {
            Map<String, Object> resp = aiAgentClient.generate(req);
            ctx.setGeneratedQuery(str(resp, "generatedQuery"));
            ctx.setQueryPlanJson(str(resp, "queryPlan"));
            ctx.setProviderUsed(str(resp, "providerUsed"));
            ctx.setProviderDisplayName(str(resp, "providerDisplayName"));
            ctx.setFallbackTriggered(bool(resp, "fallbackTriggered"));
            ctx.setAiLatencyMs(longVal(resp, "latencyMs"));
            ctx.setAiInputTokens(intVal(resp, "inputTokens"));
            ctx.setAiOutputTokens(intVal(resp, "outputTokens"));
            log.debug("AI Agent ✓ | provider={} | fallback={} | latency={}ms",
                    ctx.getProviderUsed(), ctx.isFallbackTriggered(), ctx.getAiLatencyMs());
        } catch (ServiceCallException ex) {
            log.error("AI Agent call failed | status={}", ex.getStatusCode());
            ctx.setErrorCode("AI_PROVIDER_ERROR");
            ctx.setErrorMessage("The AI provider could not process your request. Try rephrasing.");
        }
    }

    private void stepMcpConnector(PipelineContext ctx) {
        // Build ConnectorSpec from Orchestrator config (no hardcoded DB URLs here)
        Map<String, Object> connector = new HashMap<>();
        connector.put("connectorKey", props.dbNameFor(ctx.getDbType()));
        connector.put("dbType",       ctx.getDbType());
        connector.put("allowedTables", props.schemaFor(ctx.getDbType())
                .replaceAll("\\(.*?\\)", "").trim());
        // jdbcUrl, username, password, mongoUri injected from Orchestrator's env
        // (Orchestrator holds DB connection config; MCP is connectionless by design)
        connector.put("jdbcUrl",  System.getenv().getOrDefault(
                ctx.getDbType() + "_URL", "jdbc:mysql://localhost:3306/db_employees"));
        connector.put("username", System.getenv().getOrDefault(ctx.getDbType() + "_USER", "root"));
        connector.put("password", System.getenv().getOrDefault(ctx.getDbType() + "_PASS", ""));
        connector.put("mongoUri", System.getenv().getOrDefault("MONGO_URI", "mongodb://localhost:27017/db_orders"));
        connector.put("mongoDatabaseName", props.dbNameFor(ctx.getDbType()));

        Map<String, Object> req = new HashMap<>();
        req.put("requestId",        ctx.getRequestId());
        req.put("query",            ctx.getGeneratedQuery());
        req.put("connector",        connector);
        req.put("originalQuestion", ctx.getNormalizedQuery());
        req.put("aiProvider",       ctx.getProviderUsed());

        try {
            Map<String, Object> resp = mcpClient.execute(req);
            Object payload = resp.get("data");
            if (payload instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> rows = (List<Map<String, Object>>) list;
                ctx.setData(rows);
                ctx.setRowCount(rows.size());
            }
            ctx.setDbExecutionTimeMs(longVal(resp, "executionTimeMs"));
            log.debug("MCP Connector ✓ | rows={} | db={}ms", ctx.getRowCount(), ctx.getDbExecutionTimeMs());
        } catch (ServiceCallException ex) {
            log.error("MCP Connector failed | status={}", ex.getStatusCode());
            ctx.setErrorCode("DATABASE_ERROR");
            ctx.setErrorMessage("The selected database could not execute the query. Please try again.");
        }
    }

    private void stepCacheStore(PipelineContext ctx) {
        if (ctx.getData() == null || ctx.getData().isEmpty()) return;

        String cacheKey = buildCacheKey(ctx.getNormalizedQuery(),
                ctx.getDbType(), ctx.getResolvedProvider());

        Map<String, Object> req = new HashMap<>();
        req.put("key",              cacheKey);
        req.put("payload",          ctx.getData());
        req.put("originalQuestion", ctx.getNormalizedQuery());
        req.put("aiProvider",       ctx.getProviderUsed());
        req.put("dbType",           ctx.getDbType());
        req.put("rowCount",         ctx.getRowCount());

        cacheClient.put("query-results", req);
        ctx.setCacheKey(cacheKey);
    }

    private void stepSessionHistory(PipelineContext ctx, boolean success) {
        if (ctx.getUserId() == null) return;

        Map<String, Object> req = new HashMap<>();
        req.put("requestId",      ctx.getRequestId());
        req.put("question",       ctx.getOriginalQuestion());
        req.put("aiProvider",     ctx.getProviderUsed());
        req.put("database",       ctx.getDbType());
        req.put("success",        success);
        req.put("rowCount",       ctx.getRowCount());
        req.put("executionTimeMs", ctx.elapsedMs());

        sessionClient.appendHistory(ctx.getUserId(), req);
    }

    // ── Response builders ─────────────────────────────────────────────────────

    private QueryResponse buildSuccessResponse(PipelineContext ctx) {
        eventProducer.publishAuditLog(ctx, true, null);
        return QueryResponse.builder()
                .requestId(ctx.getRequestId())
                .aiMode(ctx.getAiMode() != null ? ctx.getAiMode() : "AUTO")
                .dbType(ctx.getDbType())
                .cacheHit(ctx.isCacheHit())
                .data(ctx.getData() != null ? ctx.getData() : List.of())
                .rowCount(ctx.getRowCount())
                .executionTime(ctx.elapsedMs())
                .fallbackTriggered(ctx.isFallbackTriggered())
                .build();
    }

    private QueryResponse buildErrorResponse(PipelineContext ctx) {
        if (props.isSessionHistoryEnabled() && ctx.getUserId() != null) {
            stepSessionHistory(ctx, false);
        }
        eventProducer.publishAuditLog(ctx, false, ctx.getErrorCode());
        meterRegistry.counter("orchestrator.pipeline",
                "result", "error",
                "errorCode", ctx.getErrorCode() != null ? ctx.getErrorCode() : "UNKNOWN").increment();
        return QueryResponse.builder()
                .requestId(ctx.getRequestId())
                .errorCode(ctx.getErrorCode())
                .errorMessage(ctx.getErrorMessage())
                .build();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String buildCacheKey(String question, String dbType, String provider) {
        String input = question + "|" + (dbType != null ? dbType : "") + "|" + (provider != null ? provider : "");
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private String  str(Map<String, Object> m, String k)  { Object v = m.get(k); return v != null ? v.toString() : null; }
    private boolean bool(Map<String, Object> m, String k)  { Object v = m.get(k); if (v instanceof Boolean b) return b; return v != null && Boolean.parseBoolean(v.toString()); }
    private int     intVal(Map<String, Object> m, String k) { Object v = m.get(k); if (v instanceof Number n) return n.intValue(); try { return v != null ? Integer.parseInt(v.toString()) : 0; } catch (Exception e) { return 0; } }
    private long    longVal(Map<String, Object> m, String k){ Object v = m.get(k); if (v instanceof Number n) return n.longValue(); try { return v != null ? Long.parseLong(v.toString()) : 0L; } catch (Exception e) { return 0L; } }
}
