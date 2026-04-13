package com.queriai.monitoring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – AI Monitoring Service  (Microservice #8)
 *
 * The observability backbone for the AI layer of the platform.
 *
 * ── What it tracks ───────────────────────────────────────────────────────
 *   Token usage      → input + output tokens per provider per request
 *   Cost estimation  → USD cost derived from token × price_per_1k_tokens
 *   Latency          → p50 / p95 / p99 / max per provider and DB type
 *   Error rate       → failures / total per provider per hour
 *   Model usage      → which model was used (GPT-4o, llama3.2, etc.)
 *   Cache hit rate   → % of requests served from cache
 *   Fallback rate    → % of requests that fell back to secondary provider
 *   DB execution     → query latency and success rate per DB type
 *
 * ── Input (Kafka consumers) ──────────────────────────────────────────────
 *   ai-requests         → request metadata (question, provider, tokens_in)
 *   ai-responses        → response metadata (tokens_out, latency, success)
 *   mcp-query-executed  → DB execution results per request
 *
 * ── Output (REST API for Grafana) ────────────────────────────────────────
 *   GET /api/metrics/usage        → token usage over time
 *   GET /api/metrics/cost         → cost breakdown by provider and period
 *   GET /api/metrics/performance  → latency percentiles by provider
 *   GET /api/metrics/errors       → error rates by provider and DB type
 *   GET /api/metrics/summary      → all-in-one dashboard summary
 *
 * ── Cost model ───────────────────────────────────────────────────────────
 *   Prices per 1K tokens configured in application.yml.
 *   Config-driven → update via Config Server without redeployment.
 *   @RefreshScope on CostCalculator bean picks up new prices live.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableKafka
@EnableScheduling
public class AiMonitoringApplication {
    public static void main(String[] args) {
        SpringApplication.run(AiMonitoringApplication.class, args);
    }
}
