package com.queriai.aiagent.provider;

import com.queriai.aiagent.config.AiAgentProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Routes AI calls to the correct ChatModel with timeout enforcement
 * and Resilience4j circuit breakers per provider.
 *
 * Each provider has its own named circuit breaker:
 *   ollama-cb    → opens after 3/5 failures; waits 30s before retrying
 *   openai-cb    → same config
 *   anthropic-cb → same config
 *
 * Virtual threads (Java 21) are used for timeout-enforced AI calls.
 * Each call blocks a virtual thread for up to N seconds — this costs
 * almost nothing compared to platform threads.
 *
 * The caller (AiCallOrchestrator) decides which provider to try and in
 * what order. This class only handles the actual model invocation.
 */
@Slf4j
@Component
public class AiProviderRouter {

    private final ChatModel           ollamaModel;
    private final ChatModel           openAiModel;
    private final ChatModel           anthropicModel;
    private final AiAgentProperties   props;
    private final ExecutorService     pool;

    public AiProviderRouter(
            @Qualifier("ollamaChatModel")    ChatModel ollamaModel,
            @Qualifier("openAiChatModel")    ChatModel openAiModel,
            @Qualifier("anthropicChatModel") ChatModel anthropicModel,
            AiAgentProperties props) {
        this.ollamaModel    = ollamaModel;
        this.openAiModel    = openAiModel;
        this.anthropicModel = anthropicModel;
        this.props          = props;
        this.pool           = Executors.newVirtualThreadPerTaskExecutor();
    }

    // ── Per-provider call methods (each has its own circuit breaker) ──────────

    @CircuitBreaker(name = "ollama-cb", fallbackMethod = "ollamaFallback")
    public ProviderCallResult callOllama(String systemPrompt, String userQuestion) {
        log.debug("Calling Ollama | question preview={}", preview(userQuestion));
        String raw = callWithTimeout(ollamaModel, systemPrompt, userQuestion,
                props.getTimeouts().getOllamaSeconds());
        return ProviderCallResult.success(raw, "OLLAMA", "Ollama (Local)");
    }

    @CircuitBreaker(name = "openai-cb", fallbackMethod = "openAiFallback")
    public ProviderCallResult callOpenAi(String systemPrompt, String userQuestion) {
        log.debug("Calling OpenAI | question preview={}", preview(userQuestion));
        String raw = callWithTimeout(openAiModel, systemPrompt, userQuestion,
                props.getTimeouts().getOpenaiSeconds());
        return ProviderCallResult.success(raw, "OPENAI", "OpenAI GPT-4o");
    }

    @CircuitBreaker(name = "anthropic-cb", fallbackMethod = "anthropicFallback")
    public ProviderCallResult callAnthropic(String systemPrompt, String userQuestion) {
        log.debug("Calling Anthropic Claude");
        String raw = callWithTimeout(anthropicModel, systemPrompt, userQuestion,
                props.getTimeouts().getAnthropicSeconds());
        return ProviderCallResult.success(raw, "CLAUDE", "Anthropic Claude 3.5");
    }

    // ── Circuit breaker fallbacks ─────────────────────────────────────────────

    public ProviderCallResult ollamaFallback(String sp, String q, Throwable ex) {
        log.warn("Ollama CB OPEN | {}", ex.getMessage());
        return ProviderCallResult.failure("OLLAMA", ex.getMessage());
    }

    public ProviderCallResult openAiFallback(String sp, String q, Throwable ex) {
        log.warn("OpenAI CB OPEN | {}", ex.getMessage());
        return ProviderCallResult.failure("OPENAI", ex.getMessage());
    }

    public ProviderCallResult anthropicFallback(String sp, String q, Throwable ex) {
        log.warn("Anthropic CB OPEN | {}", ex.getMessage());
        return ProviderCallResult.failure("CLAUDE", ex.getMessage());
    }

    // ── Core call with virtual-thread timeout ─────────────────────────────────

    private String callWithTimeout(ChatModel model, String systemPrompt,
                                    String userQuestion, int timeoutSeconds) {
        Prompt prompt = new Prompt(List.of(
                new SystemMessage(systemPrompt),
                new UserMessage(userQuestion)));

        Future<String> future = pool.submit(() ->
                model.call(prompt).getResult().getOutput().getContent());

        try {
            String result = future.get(timeoutSeconds, TimeUnit.SECONDS);
            log.debug("AI call complete | provider={} | responseLen={}",
                    model.getClass().getSimpleName(), result.length());
            return result;
        } catch (java.util.concurrent.TimeoutException ex) {
            future.cancel(true);
            throw new RuntimeException("AI call timed out after " + timeoutSeconds + "s");
        } catch (java.util.concurrent.ExecutionException ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            throw new RuntimeException("AI call failed: " + cause.getMessage(), cause);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("AI call interrupted");
        }
    }

    private String preview(String s) {
        return s != null && s.length() > 80 ? s.substring(0, 80) + "..." : s;
    }

    // ── Result type ───────────────────────────────────────────────────────────

    public record ProviderCallResult(
            boolean success,
            String  rawResponse,
            String  providerKey,
            String  providerDisplayName,
            String  errorMessage
    ) {
        public static ProviderCallResult success(String raw, String key, String name) {
            return new ProviderCallResult(true, raw, key, name, null);
        }
        public static ProviderCallResult failure(String key, String error) {
            return new ProviderCallResult(false, null, key, null, error);
        }
    }
}
