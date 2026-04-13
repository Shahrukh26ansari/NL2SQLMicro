package com.queriai.audit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – Audit & Logging Service  (Microservice #6)
 *
 * Consumes events from four Kafka topics and persists them to
 * a dedicated MySQL audit database. Never receives user requests
 * directly — it is a pure Kafka consumer + query API.
 *
 * Topics consumed:
 *   audit-logs          → generic audit events from any service
 *   mcp-query-executed  → every DB query execution (success/failure)
 *   system-errors       → critical errors requiring ops attention
 *   session-events      → SESSION_CREATED / SESSION_INVALIDATED
 *
 * Exposes REST API for audit trail queries:
 *   GET /api/audit/queries          → paginated query history
 *   GET /api/audit/queries/{id}     → single record detail
 *   GET /api/audit/errors           → system error log
 *   GET /api/audit/sessions         → session event log
 *   GET /api/audit/stats/summary    → aggregate counts by provider/db/day
 *
 * Design principles:
 *   - Consumer group "audit-service-group" with 3 concurrent threads
 *   - Batch acknowledgement (commit after 100ms or 50 records)
 *   - JPA batch inserts (50 records per INSERT batch)
 *   - Schema managed by Flyway — zero manual SQL
 *   - Scheduled purge job clears records older than 90 days
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableKafka
@EnableScheduling
public class AuditServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuditServiceApplication.class, args);
    }
}
