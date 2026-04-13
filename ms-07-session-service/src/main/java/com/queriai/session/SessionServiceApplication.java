package com.queriai.session;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – Session Service  (Microservice #5)
 *
 * Provides distributed, stateless session management for the platform.
 *
 * ── Core Problem Solved ─────────────────────────────────────────────────
 * All business services (Orchestrator, AI Agent, MCP Connector) are
 * stateless pods. They must not hold user state locally because:
 *   1. Requests may hit different pod replicas on each call
 *   2. Pod restarts lose in-memory state
 *   3. Horizontal scaling requires shared state
 *
 * This service is the SINGLE source of truth for user session context.
 *
 * ── What is stored per session ──────────────────────────────────────────
 *   selectedAiProvider   → last chosen AI provider (e.g. "OPENAI")
 *   selectedDatabase     → last chosen database type (e.g. "MYSQL")
 *   lastQuery            → last NL question asked
 *   queryHistory         → rolling list of recent queries (max 20)
 *   preferredPageSize    → UI preference (rows per page)
 *   createdAt            → session creation timestamp
 *   lastActivityAt       → updated on every interaction
 *
 * ── Session identity ────────────────────────────────────────────────────
 * Sessions are keyed by userId extracted from the JWT token.
 * The API Gateway injects X-User-Id header after JWT validation.
 * This service trusts that header — no auth logic needed here.
 *
 * ── Storage ─────────────────────────────────────────────────────────────
 * Hazelcast IMap "queriai-sessions"
 *   TTL: 30 minutes idle (configurable)
 *   Max: 50,000 sessions per node
 *   Backup: 1 sync replica
 *   Near-cache: 60s (hot active users served from local memory)
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class SessionServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(SessionServiceApplication.class, args);
    }
}
