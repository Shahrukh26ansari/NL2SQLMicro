package com.queriai.aiagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * QueryAI – AI Agent Service  (Microservice #3a)
 *
 * The intelligence core of the platform. Converts a validated natural-language
 * query into an executable SQL or MQL query plan using one of four AI providers.
 *
 * ── Responsibilities ────────────────────────────────────────────────────────
 *
 *  1. PROMPT CONSTRUCTION
 *     Builds a structured system prompt from the database schema context
 *     (supplied by the Orchestrator per-request — no static config here).
 *     The prompt instructs the AI to respond ONLY with a JSON query plan.
 *
 *  2. PROVIDER ROUTING (LOCAL / HYBRID / CLOUD)
 *     LOCAL  → Ollama only (free, private, low-latency)
 *     HYBRID → Ollama first, automatic fallback to configured cloud provider
 *     CLOUD  → Explicit cloud provider (OpenAI / Claude / Gemini)
 *
 *  3. CIRCUIT BREAKER PER PROVIDER
 *     Resilience4j circuit breaker for each AI provider.
 *     If OpenAI's CB is OPEN, Anthropic is tried next.
 *     Prevents cascade failures when a provider has an outage.
 *
 *  4. RESPONSE VALIDATION
 *     Validates AI response is parseable JSON.
 *     Validates it contains a SELECT/find query (never DML).
 *     Retries once with a corrective prompt if parsing fails.
 *
 *  5. KAFKA EVENT EMISSION
 *     ai-requests  → emitted when call is dispatched (for monitoring)
 *     ai-responses → emitted with token counts and latency on completion
 *
 * ── Request / Response ──────────────────────────────────────────────────────
 *
 *  POST /api/ai/generate
 *    Input:  { question, aiMode, resolvedProvider, dbType, schemaContext, requestId }
 *    Output: { requestId, queryPlan, providerUsed, fallbackTriggered, latencyMs, tokens }
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AiAgentApplication {
    public static void main(String[] args) {
        SpringApplication.run(AiAgentApplication.class, args);
    }
}
