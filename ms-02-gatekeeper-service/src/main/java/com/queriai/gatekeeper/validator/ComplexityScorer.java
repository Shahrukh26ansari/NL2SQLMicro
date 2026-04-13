package com.queriai.gatekeeper.validator;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Query Complexity Scorer
 *
 * Produces a 0–10 integer score for a natural-language query.
 * The score drives AI provider routing in the Orchestrator:
 *   0–3  → LOCAL   (simple: list, filter, single-table)
 *   4–6  → HYBRID  (moderate: aggregation, joins, conditions)
 *   7–10 → CLOUD   (complex: multi-join, subquery, vague semantics)
 *
 * Evolved from the monolith's DecisionAgent.computeScore().
 * This version is a standalone, stateless component with no Spring context
 * dependencies — easily unit-tested.
 *
 * Scoring signals (additive):
 *   +3  JOIN keywords detected
 *   +3  Subquery-hinting phrases detected
 *   +2  Aggregation keywords (SUM, AVG, COUNT, etc.)
 *   +2  Multiple AND/OR conditions (≥2)
 *   +2  Vague/semantic qualifiers (recent, senior, best, active)
 *   +2  Query length > 15 words
 *   -1  Simple TOP-N pattern detected (usually simple SELECT + ORDER BY)
 *   -2  Simple GET/SHOW/LIST/FIND...IN pattern detected
 *
 * Clamped to [0, 10].
 */
@Slf4j
@Component
public class ComplexityScorer {

    // ── Scoring signals ───────────────────────────────────────────────────────

    private static final List<String> JOIN_SIGNALS = List.of(
            "join", "with their", "along with", "including", "related",
            "combined with", "together with");

    private static final List<String> AGG_SIGNALS = List.of(
            "total", "average", "avg", "count", "sum", "maximum", "minimum",
            "max", "min", "how many", "how much");

    private static final List<String> VAGUE_SIGNALS = List.of(
            "senior", "recent", "active", "latest", "best", "top performing",
            "important", "popular", "frequent", "highest");

    private static final List<String> SUBQUERY_SIGNALS = List.of(
            "more than average", "above average", "below average",
            "who earn", "whose salary", "compared to", "greater than the",
            "less than the", "employees who");

    private static final Pattern TOP_N =
            Pattern.compile("\\btop\\s+\\d+\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern MULTI_AND_OR =
            Pattern.compile("\\b(and|or)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern SIMPLE_GET =
            Pattern.compile(".*(get|show|list|find)\\s+\\w+\\s+in\\s+\\w+.*",
                    Pattern.CASE_INSENSITIVE);

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Computes the complexity score for the given normalised query string.
     *
     * @param normalizedQuery  whitespace-collapsed, lowercase query
     * @return                 integer score in [0, 10]
     */
    public int score(String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isBlank()) return 0;

        int score = 0;
        String q = normalizedQuery;

        // Length signal
        if (q.split("\\s+").length > 15) score += 2;

        // Join complexity
        if (JOIN_SIGNALS.stream().anyMatch(q::contains)) score += 3;

        // Aggregation
        if (AGG_SIGNALS.stream().anyMatch(q::contains)) score += 2;

        // Multiple conditions
        long andOrCount = MULTI_AND_OR.matcher(q).results().count();
        if (andOrCount >= 2) score += 2;

        // Vague / semantic qualifiers
        if (VAGUE_SIGNALS.stream().anyMatch(q::contains)) score += 2;

        // Subquery hints
        if (SUBQUERY_SIGNALS.stream().anyMatch(q::contains)) score += 3;

        // Simplicity reductions
        if (TOP_N.matcher(q).find())  score -= 1;
        if (SIMPLE_GET.matcher(q).matches()) score -= 2;

        int clamped = Math.max(0, Math.min(score, 10));
        log.debug("Complexity score | raw={} | clamped={} | query={}",
                score, clamped, preview(q));
        return clamped;
    }

    /**
     * Resolves the AI mode string from a complexity score and config thresholds.
     *
     * @param score            complexity score [0,10]
     * @param cloudThreshold   score >= this → CLOUD
     * @param hybridThreshold  score >= this → HYBRID
     * @return                 "LOCAL" | "HYBRID" | "CLOUD"
     */
    public String resolveAiMode(int score, int cloudThreshold, int hybridThreshold) {
        if (score >= cloudThreshold)  return "CLOUD";
        if (score >= hybridThreshold) return "HYBRID";
        return "LOCAL";
    }

    private String preview(String s) {
        return s.length() > 80 ? s.substring(0, 80) + "..." : s;
    }
}
