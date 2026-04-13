package com.queriai.aiagent.controller;

import com.queriai.aiagent.model.AiAgentDtos.AiGenerationRequest;
import com.queriai.aiagent.model.AiAgentDtos.AiGenerationResponse;
import com.queriai.aiagent.service.AiAgentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * AI Agent Service REST Controller.
 *
 * Routes:
 *
 *   POST /api/ai/generate
 *     Generate SQL/MQL from a natural-language question.
 *     Input:  AiGenerationRequest
 *     Output: AiGenerationResponse (generatedQuery + queryPlan + metrics)
 *     Called by: Orchestrator Service
 *
 *   GET /api/ai/providers
 *     Lists all configured AI providers and their current circuit-breaker state.
 *     Called by: Angular UI (provider status display), Ops tooling
 *
 *   GET /api/ai/health
 *     Liveness probe.
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiAgentController {

    private final AiAgentService agentService;

    @PostMapping("/generate")
    public ResponseEntity<AiGenerationResponse> generate(
            @RequestBody @Valid AiGenerationRequest req,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {

        if (req.getUserId() == null && userId != null) {
            req.setUserId(userId);
        }

        log.info("Generate | reqId={} | aiMode={} | provider={} | db={}",
                req.getRequestId(), req.getAiMode(),
                req.getResolvedProvider(), req.getDbType());

        AiGenerationResponse response = agentService.generate(req);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/providers")
    public ResponseEntity<Map<String, Object>> providers() {
        return ResponseEntity.ok(Map.of(
                "providers", java.util.List.of(
                        Map.of("key", "OLLAMA",    "name", "Ollama (Local)",        "type", "LOCAL"),
                        Map.of("key", "OPENAI",    "name", "OpenAI GPT-4o",         "type", "CLOUD"),
                        Map.of("key", "CLAUDE",    "name", "Anthropic Claude 3.5",  "type", "CLOUD"),
                        Map.of("key", "GEMINI",    "name", "Google Gemini 1.5 Pro", "type", "CLOUD"),
                        Map.of("key", "AUTO",      "name", "Auto (Recommended)",    "type", "HYBRID")
                )
        ));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "ai-agent-service"));
    }
}
