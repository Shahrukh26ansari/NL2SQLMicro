package com.queriai.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.queriai.aiagent.kafka.AiAgentEventProducer;
import com.queriai.aiagent.model.AiAgentDtos.*;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * AiAgentService — primary service layer.
 *
 * Coordinates:
 *   1. Pre-call Kafka event (ai-requests)
 *   2. AiCallOrchestrator.generate() — actual AI call
 *   3. JSON → QueryPlanDto parsing
 *   4. Post-call Kafka event (ai-responses with token counts)
 *   5. Micrometer metrics (request count, latency, tokens)
 *
 * Throws AiCallOrchestrator.AiGenerationException on failure,
 * caught by GlobalAiAgentExceptionHandler.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAgentService {

    private final AiCallOrchestrator  callOrchestrator;
    private final AiAgentEventProducer eventProducer;
    private final MeterRegistry       meterRegistry;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public AiGenerationResponse generate(AiGenerationRequest req) {
        log.info("AiAgent generate | reqId={} | aiMode={} | db={}",
                req.getRequestId(), req.getAiMode(), req.getDbType());

        // Emit ai-requests event (before call — lets monitoring track in-flight requests)
        eventProducer.publishAiRequest(req);

        AiCallOrchestrator.CallOutcome outcome;
        try {
            outcome = callOrchestrator.generate(req);
        } catch (AiCallOrchestrator.AiGenerationException ex) {
            // Emit failure event
            eventProducer.publishAiResponse(req, null, ex.getCode(), ex.getMessage());
            meterRegistry.counter("ai.agent.failures",
                    "provider", req.getResolvedProvider() != null ? req.getResolvedProvider() : "UNKNOWN",
                    "errorCode", ex.getCode()).increment();
            throw ex;
        }

        // Parse the JSON plan into a typed DTO
        QueryPlanDto queryPlan = parseQueryPlan(outcome.cleanedJson());

        // Build response
        AiGenerationResponse response = AiGenerationResponse.builder()
                .requestId(req.getRequestId())
                .generatedQuery(outcome.primaryQuery())
                .queryType("MONGODB".equalsIgnoreCase(req.getDbType()) ? "MQL" : "SQL")
                .targetDatabase(req.getDatabaseName())
                .multiDb(outcome.isMultiDb())
                .queryPlan(queryPlan)
                .providerUsed(outcome.providerKey())
                .providerDisplayName(outcome.providerDisplayName())
                .fallbackTriggered(outcome.fallbackTriggered())
                .latencyMs(outcome.latencyMs())
                .inputTokens(outcome.inputTokens())
                .outputTokens(outcome.outputTokens())
                .build();

        // Emit ai-responses event (consumed by AI Monitoring Service)
        eventProducer.publishAiResponse(req, outcome, null, null);

        // Micrometer metrics
        meterRegistry.counter("ai.agent.requests",
                "provider",  outcome.providerKey(),
                "aiMode",    req.getAiMode(),
                "fallback",  String.valueOf(outcome.fallbackTriggered())).increment();
        meterRegistry.summary("ai.agent.latency.ms",
                "provider", outcome.providerKey()).record(outcome.latencyMs());
        meterRegistry.summary("ai.agent.tokens.total",
                "provider", outcome.providerKey())
                .record(outcome.inputTokens() + outcome.outputTokens());

        log.info("AiAgent ✓ | reqId={} | provider={} | fallback={} | latency={}ms | tokens={}",
                req.getRequestId(), outcome.providerKey(),
                outcome.fallbackTriggered(), outcome.latencyMs(),
                outcome.inputTokens() + outcome.outputTokens());

        return response;
    }

    // ── JSON → DTO ────────────────────────────────────────────────────────────

    private QueryPlanDto parseQueryPlan(String json) {
        if (json == null) return null;
        try {
            JsonNode root = MAPPER.readTree(json);
            String type   = root.path("type").asText("single");

            if ("join".equals(type)) {
                List<QueryPlanDto.DbQueryDto> queries = new ArrayList<>();
                for (JsonNode q : root.path("queries")) {
                    queries.add(QueryPlanDto.DbQueryDto.builder()
                            .database(q.path("database").asText())
                            .queryType(q.path("queryType").asText("SQL"))
                            .query(q.path("query").asText())
                            .alias(q.path("alias").asText())
                            .build());
                }
                JsonNode joinNode = root.path("join");
                QueryPlanDto.JoinSpecDto joinSpec = QueryPlanDto.JoinSpecDto.builder()
                        .type(joinNode.path("type").asText("INNER"))
                        .leftAlias(joinNode.path("leftAlias").asText())
                        .leftKey(joinNode.path("leftKey").asText())
                        .rightAlias(joinNode.path("rightAlias").asText())
                        .rightKey(joinNode.path("rightKey").asText())
                        .build();
                return QueryPlanDto.builder().type("join").queries(queries).join(joinSpec).build();
            }

            return QueryPlanDto.builder()
                    .type("single")
                    .database(root.path("database").asText())
                    .queryType(root.path("queryType").asText("SQL"))
                    .query(root.path("query").asText())
                    .build();

        } catch (Exception ex) {
            log.warn("Failed to parse query plan JSON: {}", ex.getMessage());
            return null;
        }
    }
}
