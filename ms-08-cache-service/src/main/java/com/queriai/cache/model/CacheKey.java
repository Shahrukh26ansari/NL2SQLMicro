package com.queriai.cache.model;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Deterministic cache key generator using SHA-256.
 *
 * Key design principles:
 *   1. Same inputs → always same key (deterministic, cross-pod)
 *   2. Case-normalized → "Top 5 Employees" == "top 5 employees"
 *   3. Whitespace-normalized → "top  5  employees" == "top 5 employees"
 *   4. Composite keys include all discriminating fields
 *
 * Key formats:
 *   query-results:   SHA-256(normalized_query + "|" + db_type + "|" + ai_provider)
 *   ai-responses:    SHA-256(normalized_query + "|" + ai_provider)
 *   schema-metadata: SHA-256("schema" + "|" + db_name)
 *
 * These match exactly what CacheAgent in the monolith was computing,
 * ensuring zero cache invalidation during the migration transition period.
 */
@Slf4j
@UtilityClass
public class CacheKey {

    /**
     * Key for a query execution result.
     * Includes dbType and aiProvider so "MySQL result" and "Postgres result"
     * for the same question are cached separately.
     */
    public static String forQueryResult(String question, String dbType, String aiProvider) {
        String normalized = normalize(question);
        return sha256(normalized + "|" + upper(dbType) + "|" + upper(aiProvider));
    }

    /**
     * Key for an AI-generated SQL/MQL response.
     * dbType intentionally excluded — same question to same AI provider
     * should produce the same SQL regardless of where it's stored.
     */
    public static String forAiResponse(String question, String aiProvider) {
        String normalized = normalize(question);
        return sha256(normalized + "|" + upper(aiProvider));
    }

    /**
     * Key for schema metadata (table definitions, column info).
     * Long-lived — changes only when schema is updated.
     */
    public static String forSchema(String dbName) {
        return sha256("schema|" + dbName.toLowerCase());
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private static String normalize(String input) {
        if (input == null) return "";
        return input.trim().toLowerCase().replaceAll("\\s+", " ");
    }

    private static String upper(String s) {
        return s == null ? "" : s.toUpperCase();
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is guaranteed by the JVM spec — this never throws
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
