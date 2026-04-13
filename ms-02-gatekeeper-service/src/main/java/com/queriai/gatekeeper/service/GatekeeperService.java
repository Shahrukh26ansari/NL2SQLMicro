package com.queriai.gatekeeper.service;

import com.queriai.gatekeeper.config.GatekeeperProperties;
import com.queriai.gatekeeper.exception.GatekeeperException;
import com.queriai.gatekeeper.kafka.GatekeeperEventProducer;
import com.queriai.gatekeeper.model.GatekeeperRequest;
import com.queriai.gatekeeper.model.GatekeeperResponse;
import com.queriai.gatekeeper.validator.ComplexityScorer;
import com.queriai.gatekeeper.validator.PromptInjectionDetector;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * GatekeeperService — main validation and routing pipeline.
 *
 * Pipeline steps (in order):
 *
 *   Step 1 — Rate limit check (fails fast before any computation)
 *   Step 2 — Input validation (empty, length bounds)
 *   Step 3 — Provider and database allowlist check
 *   Step 4 — Prompt injection detection (security scan)
 *   Step 5 — Input normalisation (trim, lowercase, collapse whitespace)
 *   Step 6 — Complexity scoring
 *   Step 7 — AI mode and provider resolution
 *   Step 8 — Audit event emission (Kafka, async)
 *
 * Each step can throw a GatekeeperException which is caught by
 * GlobalGatekeeperExceptionHandler and formatted as a JSON error response.
 * The Kafka event is emitted AFTER a successful pipeline — failures
 * are emitted separately with their error code for audit purposes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GatekeeperService {

    private final RateLimitService          rateLimitService;
    private final PromptInjectionDetector   injectionDetector;
    private final ComplexityScorer          complexityScorer;
    private final GatekeeperEventProducer   eventProducer;
    private final GatekeeperProperties      props;
    private final MeterRegistry             meterRegistry;

    /**
     * Runs the full gatekeeper pipeline for the given request.
     *
     * @param req  the inbound request (from Orchestrator or API Gateway)
     * @return     GatekeeperResponse with routing decision + normalised query
     * @throws GatekeeperException on any validation, security, or rate-limit failure
     */
    public GatekeeperResponse validate(GatekeeperRequest req) {
        long start = System.currentTimeMillis();

        // ── Step 1: Rate limiting ─────────────────────────────────────────────
        String rateLimitKey = rateLimitService.resolveKey(req.getUserId(), req.getClientIp());
        try {
            rateLimitService.checkAndConsume(rateLimitKey);
        } catch (GatekeeperException ex) {
            meterRegistry.counter("gatekeeper.rejections", "reason", "rate_limit").increment();
            eventProducer.publishRejection(req, ex.getErrorCode());
            throw ex;
        }

        // ── Step 2: Basic input validation ───────────────────────────────────
        String rawQuery = req.getQuery();
        if (rawQuery == null || rawQuery.isBlank()) {
            reject(req, GatekeeperException.emptyQuery());
        }
        if (rawQuery.trim().length() < props.getValidation().getMinLength()) {
            reject(req, GatekeeperException.tooShort(props.getValidation().getMinLength()));
        }
        if (rawQuery.trim().length() > props.getValidation().getMaxLength()) {
            reject(req, GatekeeperException.tooLong(props.getValidation().getMaxLength()));
        }

        // ── Step 3: Provider and database allowlist ───────────────────────────
        String provider = req.getAiProvider() != null
                ? req.getAiProvider().toUpperCase() : "AUTO";
        if (!props.getAllowedProviders().contains(provider)) {
            reject(req, GatekeeperException.invalidProvider(provider, props.getAllowedProviders()));
        }

        String database = req.getDatabase() != null
                ? req.getDatabase().toUpperCase() : null;
        if (database == null || !props.getAllowedDatabases().contains(database)) {
            reject(req, GatekeeperException.invalidDatabase(
                    req.getDatabase(), props.getAllowedDatabases()));
        }

        // ── Step 4: Prompt injection detection ───────────────────────────────
        PromptInjectionDetector.DetectionResult detection =
                injectionDetector.detect(rawQuery);
        if (!detection.safe()) {
            meterRegistry.counter("gatekeeper.rejections", "reason", "security_violation").increment();
            eventProducer.publishSecurityViolation(req, detection.violationPattern());
            // Intentionally vague message — don't reveal which pattern matched
            throw GatekeeperException.securityViolation("");
        }

        // ── Step 5: Normalise ─────────────────────────────────────────────────
        String normalized = rawQuery.trim()
                .toLowerCase()
                .replaceAll("\\s+", " ");

        // ── Step 6: Complexity scoring ────────────────────────────────────────
        int complexityScore = complexityScorer.score(normalized);

        // ── Step 7: AI mode resolution ────────────────────────────────────────
        GatekeeperProperties.Complexity comp = props.getComplexity();
        boolean providerOverridden = !"AUTO".equals(provider);

        String aiMode;
        String resolvedProvider;

        if (providerOverridden) {
            // Explicit provider override — respect it, derive aiMode from provider type
            resolvedProvider = provider;
            aiMode = "OLLAMA".equals(provider) ? "LOCAL" : "CLOUD";
        } else {
            // AUTO routing — use complexity score
            aiMode = complexityScorer.resolveAiMode(complexityScore,
                    comp.getCloudThreshold(), comp.getHybridThreshold());
            resolvedProvider = switch (aiMode) {
                case "CLOUD"  -> "OPENAI";   // default cloud provider
                case "HYBRID" -> "OLLAMA";   // try local first
                default       -> "OLLAMA";   // LOCAL
            };
        }

        long processingTime = System.currentTimeMillis() - start;

        // ── Step 8: Emit audit event ──────────────────────────────────────────
        GatekeeperResponse response = GatekeeperResponse.builder()
                .requestId(req.getRequestId())
                .normalizedQuery(normalized)
                .originalQuery(rawQuery)
                .aiMode(aiMode)
                .resolvedProvider(resolvedProvider)
                .dbType(database)
                .complexityScore(complexityScore)
                .providerOverridden(providerOverridden)
                .processingTimeMs(processingTime)
                .build();

        eventProducer.publishAuditLog(req, response);

        meterRegistry.counter("gatekeeper.requests.validated",
                "aiMode", aiMode, "provider", resolvedProvider).increment();
        meterRegistry.summary("gatekeeper.processing.ms").record(processingTime);

        log.info("Gatekeeper ✓ | reqId={} | score={} | aiMode={} | provider={} | db={} | {}ms",
                req.getRequestId(), complexityScore, aiMode,
                resolvedProvider, database, processingTime);

        return response;
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private void reject(GatekeeperRequest req, GatekeeperException ex) {
        meterRegistry.counter("gatekeeper.rejections", "reason",
                ex.getErrorCode().toLowerCase()).increment();
        eventProducer.publishRejection(req, ex.getErrorCode());
        throw ex;
    }
}
