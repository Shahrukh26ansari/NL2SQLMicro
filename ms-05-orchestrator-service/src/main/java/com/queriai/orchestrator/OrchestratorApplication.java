package com.queriai.orchestrator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * QueryAI – Orchestrator Service
 *
 * Central pipeline coordinator. Enforces the strict agent execution order
 * derived directly from the monolith's QueryService:
 *
 * ┌─────────────────────────────────────────────────────────────────────┐
 * │                   PIPELINE EXECUTION ORDER                          │
 * │                                                                     │
 * │  1. GATEKEEPER   Validate, normalise, detect injection, rate-limit  │
 * │  2. SESSION      Touch session TTL, retrieve user preferences       │
 * │  3. CACHE CHECK  ← MANDATORY FIRST — check before any AI/DB call   │
 * │                                                                     │
 * │     ┌── CACHE HIT ──────────────────────────────────────────────┐   │
 * │     │  Return cached result immediately.                        │   │
 * │     │  No AI call. No DB call.                                  │   │
 * │     └───────────────────────────────────────────────────────────┘   │
 * │                                                                     │
 * │     ┌── CACHE MISS ─────────────────────────────────────────────┐   │
 * │     │  4. AI AGENT     Generate SQL/MQL from natural language   │   │
 * │     │  5. MCP CONNECTOR Execute query against target database   │   │
 * │     │  6. CACHE STORE  Store result in Hazelcast (TTL 5min)     │   │
 * │     │  7. SESSION HIST Append query to session history          │   │
 * │     └───────────────────────────────────────────────────────────┘   │
 * │                                                                     │
 * │  8. RESPONSE     Build and return QueryResponse to Angular          │
 * └─────────────────────────────────────────────────────────────────────┘
 *
 * The Orchestrator has NO business logic of its own — it is purely
 * a flow controller. All intelligence lives in the downstream services.
 *
 * Resilience:
 *   Circuit breaker per downstream service.
 *   Cache and Session failures are non-fatal — pipeline continues.
 *   Gatekeeper, AI Agent, MCP failures are fatal — returns error response.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class OrchestratorApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrchestratorApplication.class, args);
    }
}
