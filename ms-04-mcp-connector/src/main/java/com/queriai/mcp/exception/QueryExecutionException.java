package com.queriai.mcp.exception;

import lombok.Getter;

/**
 * Thrown during query execution by SqlQueryExecutor or MongoQueryExecutor.
 *
 * Error codes and their meanings:
 *   DB_UNREACHABLE      → Host is not reachable (caught before query runs)
 *   QUERY_TIMEOUT       → Query exceeded the timeout threshold
 *   EXECUTION_FAILED    → JDBC/Mongo error during actual execution
 *   CIRCUIT_OPEN        → Resilience4j circuit breaker is open
 *   UNSUPPORTED_MQL     → Unknown MongoDB operation pattern
 *   SCHEMA_MISMATCH     → SQL references unknown tables
 *   NOT_SELECT          → Non-SELECT statement was attempted
 *   UNSAFE_KEYWORD      → SQL contains blacklisted keyword (DML/DDL)
 *   INJECTION_PATTERN   → SQL injection pattern detected
 *   EMPTY_SQL           → Empty query string
 *   QUERY_TOO_LONG      → Query exceeds max length
 */
@Getter
public class QueryExecutionException extends RuntimeException {

    private final String errorCode;

    public QueryExecutionException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public QueryExecutionException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
