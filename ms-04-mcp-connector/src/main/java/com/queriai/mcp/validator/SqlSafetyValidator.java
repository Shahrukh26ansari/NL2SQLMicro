package com.queriai.mcp.validator;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Five-layer SQL safety validator.
 *
 * Evolved directly from the monolith's SqlValidator with two additions:
 *   L6: Max query length guard (prevents oversized payloads)
 *   L7: Read-only keyword enforcement (explicit guard on top of read-only conn)
 *
 * Layer summary:
 *   L1: Must start with SELECT
 *   L2: No dangerous DML/DDL keywords
 *   L3: No SQL injection patterns
 *   L4: Must reference at least one known table (if whitelist provided)
 *   L5: LIMIT injection (add if missing)
 *   L6: Max length guard
 *   L7: No multiple statements (semicolon-delimited)
 *
 * Returns a Result record — callers check result.ok() before executing.
 */
@Slf4j
@Component
public class SqlSafetyValidator {

    @Value("${mcp.query.max-rows:1000}")
    private int maxRows;

    @Value("${mcp.query.default-limit:500}")
    private int defaultLimit;

    private static final int MAX_QUERY_LENGTH = 4096;

    private static final Pattern SELECT_START =
            Pattern.compile("^\\s*SELECT\\b", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern LIMIT_PRESENT =
            Pattern.compile("\\bLIMIT\\s+\\d+", Pattern.CASE_INSENSITIVE);

    private static final List<String> BLACKLIST = List.of(
            "DROP", "DELETE", "INSERT", "UPDATE", "TRUNCATE", "EXEC",
            "EXECUTE", "CREATE", "ALTER", "GRANT", "REVOKE",
            "OUTFILE", "DUMPFILE", "LOAD_FILE", "INTO OUTFILE");

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("--"),
            Pattern.compile("/\\*.*?\\*/",           Pattern.DOTALL),
            Pattern.compile(";\\s*\\S"),              // multiple statements
            Pattern.compile("\\bSLEEP\\s*\\(",       Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bBENCHMARK\\s*\\(",   Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bUNION\\s+SELECT\\b",  Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bINFORMATION_SCHEMA\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bPG_SLEEP\\s*\\(",    Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bWAITFOR\\s+DELAY\\b",Pattern.CASE_INSENSITIVE),
            Pattern.compile("0x[0-9a-fA-F]{4,}")     // hex encoding attacks
    );

    public Result validate(String sql, List<String> allowedTables) {
        if (sql == null || sql.isBlank())
            return Result.fail("EMPTY_SQL", "Query cannot be empty");

        // L6: Length guard
        if (sql.length() > MAX_QUERY_LENGTH)
            return Result.fail("QUERY_TOO_LONG",
                    "Query exceeds maximum length of " + MAX_QUERY_LENGTH + " characters");

        // L1: SELECT only
        if (!SELECT_START.matcher(sql).find())
            return Result.fail("NOT_SELECT", "Only SELECT queries are permitted");

        // L2: Blacklisted keywords
        String upper = sql.toUpperCase();
        for (String kw : BLACKLIST) {
            if (upper.contains(kw))
                return Result.fail("UNSAFE_KEYWORD",
                        "Query contains unsafe keyword: " + kw);
        }

        // L3: Injection patterns
        for (Pattern p : INJECTION_PATTERNS) {
            if (p.matcher(sql).find())
                return Result.fail("INJECTION_PATTERN",
                        "Query contains an unsafe pattern");
        }

        // L4: Table whitelist
        if (allowedTables != null && !allowedTables.isEmpty()) {
            String lower = sql.toLowerCase();
            boolean hasKnownTable = allowedTables.stream()
                    .anyMatch(t -> lower.contains(t.toLowerCase()));
            if (!hasKnownTable)
                return Result.fail("SCHEMA_MISMATCH",
                        "Query does not reference any known tables for this database. " +
                        "Known tables: " + allowedTables);
        }

        // L5: Inject LIMIT if missing
        String safe = ensureLimit(sql);

        // L7: Clamp LIMIT to maxRows
        safe = clampLimit(safe);

        return Result.pass(safe);
    }

    private String ensureLimit(String sql) {
        if (LIMIT_PRESENT.matcher(sql).find()) return sql;
        String t = sql.stripTrailing();
        return t.endsWith(";")
                ? t.substring(0, t.length() - 1) + " LIMIT " + defaultLimit + ";"
                : t + " LIMIT " + defaultLimit;
    }

    private String clampLimit(String sql) {
        Pattern pattern = Pattern.compile("(?i)\\bLIMIT\\s+(\\d+)");

        return pattern.matcher(sql).replaceAll(match -> {
            try {
                int n = Integer.parseInt(match.group(1));
                return "LIMIT " + Math.min(n, maxRows);
            } catch (NumberFormatException e) {
                return "LIMIT " + defaultLimit;
            }
        });
    }

    public record Result(boolean ok, String sql, String code, String detail) {
        static Result pass(String sql)             { return new Result(true,  sql,  null, null); }
        static Result fail(String code, String msg){ return new Result(false, null, code, msg);  }
    }
}
