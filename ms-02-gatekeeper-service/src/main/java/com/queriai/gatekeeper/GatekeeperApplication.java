package com.queriai.gatekeeper;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.context.config.annotation.RefreshScope;

/**
 * QueryAI – AI Gatekeeper Service  (Microservice #2)
 *
 * The first domain service that processes an inbound query after the
 * API Gateway's JWT/rate-limit checks. It is the SECURITY and ROUTING
 * intelligence layer.
 *
 * ── Responsibilities ────────────────────────────────────────────────────
 *
 *  1. INPUT VALIDATION
 *     - Empty / too-short / too-long query rejection
 *     - Allowed provider and database type validation
 *     - Input normalisation (trim, collapse whitespace, lowercase)
 *
 *  2. SECURITY — PROMPT INJECTION DETECTION (7-pattern suite)
 *     - System-prompt override attempts ("ignore all instructions")
 *     - Role-play injection ("you are now", "act as")
 *     - Direct DML injection ("DROP TABLE", "DELETE FROM")
 *     - Encoding attacks (hex-encoded payloads)
 *     - Returns SECURITY_VIOLATION on detection — never processes the query
 *
 *  3. PER-USER RATE LIMITING (Hazelcast + Bucket4j)
 *     - Token bucket per userId (from X-User-Id header)
 *     - Falls back to IP-based bucket if no userId present
 *     - Distributed across all Gatekeeper pod replicas via Hazelcast IMap
 *     - Returns RATE_LIMIT_EXCEEDED with Retry-After header
 *
 *  4. COMPLEXITY SCORING (0–10 scale)
 *     - Scores the query for complexity using keyword heuristics
 *     - JOIN keywords, aggregation, subquery hints, multi-condition, length
 *     - Score drives AI provider selection: LOCAL / HYBRID / CLOUD
 *
 *  5. ROUTING DECISION
 *     - aiMode:  LOCAL (score 0–3) | HYBRID (score 4–6) | CLOUD (score 7–10)
 *     - respects explicit provider override from request
 *     - dbType:  echoes the caller's selected database
 *
 *  6. AUDIT EVENT EMISSION
 *     - Publishes every validated request to Kafka "audit-logs" topic
 *     - Security violations published to "system-errors" topic
 *
 * ── Request / Response ───────────────────────────────────────────────────
 *
 *  POST /api/gatekeeper/validate
 *    Input:  { "query", "aiProvider", "database", "requestId" }
 *    Output: { "requestId", "normalizedQuery", "aiMode", "dbType",
 *               "complexityScore", "resolvedProvider" }
 *
 * ── Callers ──────────────────────────────────────────────────────────────
 *  API Gateway (for pre-validation)
 *  Orchestrator Service (for routing decisions)
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class GatekeeperApplication {
    public static void main(String[] args) {
        SpringApplication.run(GatekeeperApplication.class, args);
    }
}
