package com.queriai.aiagent.validator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Validates AI-generated query responses before they are passed to the MCP Connector.
 *
 * Three validation layers:
 *
 *   L1 — JSON parseability: response must be valid JSON
 *   L2 — Schema validity: JSON must contain required fields (type, query/queries)
 *   L3 — Safety check: generated SQL/MQL must not contain DML keywords
 *
 * Returns a ValidationResult with the parsed query string on success,
 * or an error detail on failure.
 *
 * On validation failure the AI Agent retries once with a corrective prompt
 * (handled in AiCallOrchestrator). On second failure the request fails.
 */
@Slf4j
@Component
public class AiResponseValidator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // DML patterns that must NEVER appear in AI-generated queries
    private static final List<Pattern> DML_PATTERNS = List.of(
            Pattern.compile("\\bINSERT\\s+INTO\\b",   Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bUPDATE\\s+\\w+\\s+SET\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bDELETE\\s+FROM\\b",   Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bDROP\\s+TABLE\\b",    Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bTRUNCATE\\b",         Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bALTER\\s+TABLE\\b",   Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bCREATE\\s+TABLE\\b",  Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bGRANT\\b",            Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bREVOKE\\b",           Pattern.CASE_INSENSITIVE)
    );

    /**
     * Validates the raw AI response string.
     *
     * @param rawResponse  the complete AI output string
     * @return             ValidationResult.pass(parsedQuery) or ValidationResult.fail(detail)
     */
    public ValidationResult validate(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            return ValidationResult.fail("EMPTY_RESPONSE", "AI returned an empty response");
        }

        // Strip markdown code fences if AI wrapped the JSON in ```json ... ```
        String cleaned = stripMarkdown(rawResponse.trim());

        // L1: JSON parseability
        JsonNode root;
        try {
            root = MAPPER.readTree(cleaned);
        } catch (Exception ex) {
            log.warn("AI response is not valid JSON | preview={}", preview(cleaned));
            return ValidationResult.fail("INVALID_JSON",
                    "AI response is not valid JSON: " + ex.getMessage());
        }

        // L2: Required fields
        String type = root.path("type").asText("");
        if (type.isBlank()) {
            return ValidationResult.fail("MISSING_TYPE",
                    "AI response missing 'type' field (expected 'single' or 'join')");
        }

        if ("single".equals(type)) {
            String query = root.path("query").asText("");
            if (query.isBlank()) {
                return ValidationResult.fail("MISSING_QUERY",
                        "AI response missing 'query' field for single-DB plan");
            }
            // L3: DML safety check
            ValidationResult safetyResult = checkDml(query);
            if (!safetyResult.valid()) return safetyResult;

            return ValidationResult.pass(cleaned, query, false);

        } else if ("join".equals(type)) {
            JsonNode queries = root.path("queries");
            if (!queries.isArray() || queries.isEmpty()) {
                return ValidationResult.fail("MISSING_QUERIES",
                        "AI response missing 'queries' array for join plan");
            }
            // Check each sub-query for DML
            for (JsonNode q : queries) {
                String subQuery = q.path("query").asText("");
                ValidationResult safetyResult = checkDml(subQuery);
                if (!safetyResult.valid()) return safetyResult;
            }
            return ValidationResult.pass(cleaned, queries.get(0).path("query").asText(), true);

        } else {
            return ValidationResult.fail("UNKNOWN_TYPE",
                    "AI response has unknown type: " + type + ". Expected 'single' or 'join'.");
        }
    }

    private ValidationResult checkDml(String query) {
        for (Pattern p : DML_PATTERNS) {
            if (p.matcher(query).find()) {
                log.warn("DML detected in AI response | query preview={}", preview(query));
                return ValidationResult.fail("DML_DETECTED",
                        "AI generated a disallowed data-modification query");
            }
        }
        return ValidationResult.pass(query, query, false);
    }

    private String stripMarkdown(String s) {
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```[a-zA-Z]*\\n?", "");
            if (s.endsWith("```")) s = s.substring(0, s.lastIndexOf("```")).trim();
        }
        return s;
    }

    private String preview(String s) {
        return s.length() > 120 ? s.substring(0, 120) + "..." : s;
    }

    // ── Result type ───────────────────────────────────────────────────────────

    public record ValidationResult(
            boolean valid,
            String cleanedJson,    // full JSON string after stripping markdown
            String primaryQuery,   // the main SQL/MQL for logging
            boolean isMultiDb,
            String errorCode,
            String errorDetail
    ) {
        static ValidationResult pass(String json, String query, boolean multiDb) {
            return new ValidationResult(true, json, query, multiDb, null, null);
        }
        static ValidationResult fail(String code, String detail) {
            return new ValidationResult(false, null, null, false, code, detail);
        }
    }
}
