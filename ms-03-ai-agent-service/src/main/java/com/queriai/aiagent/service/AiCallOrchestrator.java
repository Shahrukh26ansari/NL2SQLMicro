package com.queriai.aiagent.service;

import com.queriai.aiagent.config.AiAgentProperties;
import com.queriai.aiagent.model.AiAgentDtos.AiGenerationRequest;
import com.queriai.aiagent.provider.AiProviderRouter;
import com.queriai.aiagent.provider.AiProviderRouter.ProviderCallResult;
import com.queriai.aiagent.validator.AiResponseValidator;
import com.queriai.aiagent.validator.AiResponseValidator.ValidationResult;
import com.queriai.aiagent.prompt.PromptBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Implements the LOCAL / HYBRID / CLOUD routing strategy with automatic fallback.
 *
 * Routing decision tree:
 *
 *   resolvedProvider = OLLAMA  → LOCAL  → call Ollama only
 *   resolvedProvider = OPENAI  → CLOUD  → call OpenAI
 *   resolvedProvider = CLAUDE  → CLOUD  → call Anthropic
 *   resolvedProvider = AUTO + aiMode = LOCAL  → call Ollama
 *   resolvedProvider = AUTO + aiMode = CLOUD  → call configured cloud provider
 *   resolvedProvider = AUTO + aiMode = HYBRID → try Ollama, fallback to cloud
 *
 * Validation + retry:
 *   After each AI call, the response is validated by AiResponseValidator.
 *   If validation fails (bad JSON, DML detected), ONE retry is attempted
 *   using a corrective prompt.
 *   If the retry also fails, the error is propagated as AiGenerationException.
 *
 * Returns a CallOutcome containing:
 *   - cleanedJson      (validated JSON plan string)
 *   - providerKey      ("OLLAMA", "OPENAI", "CLAUDE")
 *   - providerName     (human-readable)
 *   - fallbackTriggered
 *   - latencyMs
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiCallOrchestrator {

    private final AiProviderRouter    router;
    private final AiResponseValidator validator;
    private final PromptBuilder       promptBuilder;
    private final AiAgentProperties   props;

    public CallOutcome generate(AiGenerationRequest req) {
        long start = System.currentTimeMillis();

        String systemPrompt = promptBuilder.buildSystemPrompt(
                req.getDbType(),
                req.getDatabaseName() != null ? req.getDatabaseName() : req.getDbType(),
                req.getSchemaContext() != null ? req.getSchemaContext() : "");

        String sanitisedQuestion = promptBuilder.sanitise(req.getQuestion());

        String aiMode  = req.getAiMode();
        String provider = req.getResolvedProvider() != null
                ? req.getResolvedProvider().toUpperCase() : "AUTO";

        log.info("AI generate | reqId={} | aiMode={} | provider={} | db={}",
                req.getRequestId(), aiMode, provider, req.getDbType());

        // ── Route by provider + aiMode ────────────────────────────────────────
        ProviderCallResult primary;

        if ("OLLAMA".equals(provider) || "LOCAL".equals(aiMode)) {
            primary = callAndValidate(router::callOllama, systemPrompt,
                    sanitisedQuestion, provider);
            if (primary.success()) {
                return buildOutcome(primary, false, start, systemPrompt, sanitisedQuestion);
            }
            // LOCAL failed — no fallback in strict LOCAL mode
            throw new AiGenerationException("AI_FAILURE",
                    "Ollama call failed: " + primary.errorMessage());
        }

        if ("OPENAI".equals(provider)) {
            primary = callAndValidate(router::callOpenAi, systemPrompt,
                    sanitisedQuestion, provider);
            if (primary.success()) {
                return buildOutcome(primary, false, start, systemPrompt, sanitisedQuestion);
            }
            throw new AiGenerationException("AI_FAILURE",
                    "OpenAI call failed: " + primary.errorMessage());
        }

        if ("CLAUDE".equals(provider)) {
            primary = callAndValidate(router::callAnthropic, systemPrompt,
                    sanitisedQuestion, provider);
            if (primary.success()) {
                return buildOutcome(primary, false, start, systemPrompt, sanitisedQuestion);
            }
            throw new AiGenerationException("AI_FAILURE",
                    "Anthropic call failed: " + primary.errorMessage());
        }

        // ── HYBRID / AUTO: try Ollama first, fallback to cloud ────────────────
        if ("HYBRID".equals(aiMode) || "AUTO".equals(provider)) {
            primary = callAndValidate(router::callOllama, systemPrompt,
                    sanitisedQuestion, "OLLAMA");
            if (primary.success()) {
                return buildOutcome(primary, false, start, systemPrompt, sanitisedQuestion);
            }

            // Ollama failed — try fallback cloud provider
            log.warn("Ollama failed ({}), falling back to {}", primary.errorMessage(),
                    props.getFallbackProvider());

            ProviderCallResult fallback = callCloudFallback(
                    systemPrompt, sanitisedQuestion);
            if (fallback.success()) {
                return buildOutcome(fallback, true, start, systemPrompt, sanitisedQuestion);
            }
            throw new AiGenerationException("AI_FAILURE",
                    "All AI providers failed. Last error: " + fallback.errorMessage());
        }

        // CLOUD mode with no explicit provider — use OpenAI as default
        primary = callAndValidate(router::callOpenAi, systemPrompt,
                sanitisedQuestion, "OPENAI");
        if (primary.success()) {
            return buildOutcome(primary, false, start, systemPrompt, sanitisedQuestion);
        }
        throw new AiGenerationException("AI_FAILURE",
                "Cloud AI call failed: " + primary.errorMessage());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Calls the provider and validates the response. Retries once on validation failure. */
    private ProviderCallResult callAndValidate(
            java.util.function.BiFunction<String, String, ProviderCallResult> callFn,
            String systemPrompt, String question, String providerLabel) {

        ProviderCallResult result;
        try {
            result = callFn.apply(systemPrompt, question);
        } catch (Exception ex) {
            log.warn("Provider {} call threw exception: {}", providerLabel, ex.getMessage());
            return ProviderCallResult.failure(providerLabel, ex.getMessage());
        }

        if (!result.success()) return result;

        ValidationResult validation = validator.validate(result.rawResponse());
        if (validation.valid()) return result;

        // Retry once with corrective prompt
        log.warn("AI response invalid ({}), retrying with corrective prompt", validation.errorCode());
        String correctionQuestion = promptBuilder.buildCorrectionPrompt(
                question, result.rawResponse());
        try {
            ProviderCallResult retry = callFn.apply(systemPrompt, correctionQuestion);
            if (!retry.success()) return retry;
            ValidationResult retryValidation = validator.validate(retry.rawResponse());
            if (retryValidation.valid()) {
                log.info("Corrective prompt retry succeeded");
                return retry;
            }
            return ProviderCallResult.failure(providerLabel,
                    "Retry also failed validation: " + retryValidation.errorDetail());
        } catch (Exception ex) {
            return ProviderCallResult.failure(providerLabel, "Retry threw: " + ex.getMessage());
        }
    }

    private ProviderCallResult callCloudFallback(String systemPrompt, String question) {
        String fallback = props.getFallbackProvider();
        return switch (fallback.toUpperCase()) {
            case "CLAUDE"    -> callAndValidate(router::callAnthropic, systemPrompt, question, "CLAUDE");
            case "ANTHROPIC" -> callAndValidate(router::callAnthropic, systemPrompt, question, "CLAUDE");
            default          -> callAndValidate(router::callOpenAi,    systemPrompt, question, "OPENAI");
        };
    }

    private CallOutcome buildOutcome(ProviderCallResult result, boolean fallback,
                                      long start, String systemPrompt, String question) {
        long latencyMs = System.currentTimeMillis() - start;
        // Rough token estimation (4 chars ≈ 1 token)
        int inputTokens  = (systemPrompt.length() + question.length()) / 4;
        int outputTokens = result.rawResponse() != null ? result.rawResponse().length() / 4 : 0;

        ValidationResult validation = validator.validate(result.rawResponse());

        return new CallOutcome(
                validation.cleanedJson(),
                result.providerKey(),
                result.providerDisplayName(),
                fallback,
                latencyMs,
                inputTokens,
                outputTokens,
                validation.primaryQuery(),
                validation.isMultiDb()
        );
    }

    // ── Types ─────────────────────────────────────────────────────────────────

    public record CallOutcome(
            String  cleanedJson,
            String  providerKey,
            String  providerDisplayName,
            boolean fallbackTriggered,
            long    latencyMs,
            int     inputTokens,
            int     outputTokens,
            String  primaryQuery,
            boolean isMultiDb
    ) {}

    public static class AiGenerationException extends RuntimeException {
        private final String code;
        public AiGenerationException(String code, String msg) { super(msg); this.code = code; }
        public String getCode() { return code; }
    }
}
