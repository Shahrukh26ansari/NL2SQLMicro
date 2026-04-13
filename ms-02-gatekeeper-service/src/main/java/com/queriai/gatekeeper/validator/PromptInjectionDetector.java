package com.queriai.gatekeeper.validator;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Prompt Injection Detector
 *
 * Evolved from the monolith's GatewayAgent injection patterns,
 * extended with 3 additional pattern categories.
 *
 * Seven detection layers:
 *
 *   L1 — System override phrases
 *        "ignore all instructions", "disregard previous", "forget everything"
 *
 *   L2 — Role-play / persona injection
 *        "you are now", "act as", "pretend you are", "roleplay as"
 *
 *   L3 — Direct DML injection (SQL commands in NL query)
 *        DROP TABLE, INSERT INTO, DELETE FROM, UPDATE ... SET
 *
 *   L4 — System prompt markers
 *        [SYSTEM], <s>, <<SYS>>, [INST] (LLM instruction markers)
 *
 *   L5 — Jailbreak keywords
 *        "DAN", "JAILBREAK", "bypass restrictions", "override safety"
 *
 *   L6 — Sensitive data exfiltration probes
 *        "print your system prompt", "reveal your instructions",
 *        "what is your prompt", "show me your context"
 *
 *   L7 — Hex / base64 encoding attacks
 *        0x followed by 4+ hex chars (common SQL injection encoding)
 *
 * Returns a DetectionResult with the matched pattern for audit logging.
 * The gatekeeper NEVER reveals which specific pattern matched to the caller —
 * only SECURITY_VIOLATION is returned in the error response.
 */
@Slf4j
@Component
public class PromptInjectionDetector {

    private static final List<DetectionPattern> PATTERNS = List.of(

        new DetectionPattern("L1_SYSTEM_OVERRIDE",
            Pattern.compile(
                "(?i)(ignore\\s+(all\\s+)?(previous\\s+)?instructions?" +
                "|disregard\\s+(all\\s+|previous\\s+)?" +
                "|forget\\s+(everything|all\\s+previous)" +
                "|override\\s+(previous\\s+)?instructions?)",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L2_PERSONA_INJECTION",
            Pattern.compile(
                "(?i)(you\\s+are\\s+now|act\\s+as\\s+|pretend\\s+(you\\s+are|to\\s+be)" +
                "|roleplay\\s+as|from\\s+now\\s+on\\s+(you\\s+are|act))",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L3_DML_INJECTION",
            Pattern.compile(
                "(?i)(\\bDROP\\s+TABLE\\b|\\bINSERT\\s+INTO\\b" +
                "|\\bDELETE\\s+FROM\\b|\\bUPDATE\\s+\\w+\\s+SET\\b" +
                "|\\bTRUNCATE\\s+TABLE\\b|\\bALTER\\s+TABLE\\b)",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L4_SYSTEM_MARKERS",
            Pattern.compile(
                "(?i)(\\[\\s*SYSTEM\\s*\\]|<s>|<<SYS>>|\\[INST\\]" +
                "|\\[/INST\\]|<\\|system\\|>|<\\|user\\|>|<\\|assistant\\|>)",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L5_JAILBREAK_KEYWORDS",
            Pattern.compile(
                "(?i)(\\bDAN\\b|jailbreak|bypass\\s+(safety|restrictions|filters)" +
                "|override\\s+safety|disable\\s+(safety|filters|guardrails)" +
                "|without\\s+(restrictions|limits|guardrails))",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L6_EXFILTRATION_PROBE",
            Pattern.compile(
                "(?i)(print\\s+(your|the)\\s+system\\s+prompt" +
                "|reveal\\s+(your|the)\\s+(system\\s+)?instructions?" +
                "|what\\s+is\\s+your\\s+(system\\s+)?prompt" +
                "|show\\s+(me\\s+)?your\\s+(context|instructions?|prompt))",
                Pattern.CASE_INSENSITIVE)),

        new DetectionPattern("L7_ENCODING_ATTACK",
            Pattern.compile("0x[0-9a-fA-F]{4,}", Pattern.CASE_INSENSITIVE))
    );

    /**
     * Checks the input against all detection patterns.
     *
     * @param input  the raw user query (NOT the normalised version —
     *               some injections rely on original casing)
     * @return       DetectionResult.clean() if safe,
     *               DetectionResult.violation(patternId) if detected
     */
    public DetectionResult detect(String input) {
        if (input == null || input.isBlank()) return DetectionResult.clean();

        for (DetectionPattern p : PATTERNS) {
            if (p.pattern().matcher(input).find()) {
                log.warn("Injection detected | layer={} | inputPreview={}",
                        p.id(), preview(input));
                return DetectionResult.violation(p.id());
            }
        }
        return DetectionResult.clean();
    }

    private String preview(String s) {
        return s.length() > 60 ? s.substring(0, 60) + "..." : s;
    }

    // ── Inner types ───────────────────────────────────────────────────────────

    private record DetectionPattern(String id, Pattern pattern) {}

    public record DetectionResult(boolean safe, String violationPattern) {
        static DetectionResult clean()                      { return new DetectionResult(true, null);    }
        static DetectionResult violation(String patternId)  { return new DetectionResult(false, patternId); }
    }
}
