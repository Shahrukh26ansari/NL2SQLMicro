package com.queriai.mcp.executor;

import com.queriai.mcp.exception.QueryExecutionException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Executes validated SQL via JdbcTemplate.
 *
 * Improvements over the monolith's MySQLStrategy / PostgresStrategy:
 *   1. Resilience4j @CircuitBreaker — opens after 5 consecutive failures,
 *      preventing cascade when a DB host is down.
 *   2. Resilience4j @Retry — retries transient connection errors (up to 2x).
 *   3. Unified error sanitization — maps raw JDBC exceptions to safe messages.
 *   4. Separate from the connector factory — single responsibility.
 *
 * Circuit breaker names match application.yml resilience4j.instances.*:
 *   "mysql-cb"  for MySQL
 *   "postgres-cb" for PostgreSQL
 *
 * The @CircuitBreaker name is determined at call time via the dbType parameter.
 * Since annotations don't allow dynamic names, we have two public methods
 * (one per CB name) and route internally.
 */
@Slf4j
@Component
public class SqlQueryExecutor {

    public List<Map<String, Object>> execute(JdbcTemplate jdbc, String sql, String dbType) {
        if ("MYSQL".equalsIgnoreCase(dbType)) {
            return executeMysql(jdbc, sql);
        } else {
            return executePostgres(jdbc, sql);
        }
    }

    @CircuitBreaker(name = "mysql-cb", fallbackMethod = "sqlFallback")
    @Retry(name = "mysql-retry")
    public List<Map<String, Object>> executeMysql(JdbcTemplate jdbc, String sql) {
        return doExecute(jdbc, sql, "MYSQL");
    }

    @CircuitBreaker(name = "postgres-cb", fallbackMethod = "sqlFallback")
    @Retry(name = "postgres-retry")
    public List<Map<String, Object>> executePostgres(JdbcTemplate jdbc, String sql) {
        return doExecute(jdbc, sql, "POSTGRESQL");
    }

    private List<Map<String, Object>> doExecute(JdbcTemplate jdbc, String sql, String dbType) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(sql);
            log.info("SQL executed ✓ | type={} | rows={}", dbType, rows.size());
            return rows;
        } catch (org.springframework.jdbc.CannotGetJdbcConnectionException ex) {
            throw new QueryExecutionException("DB_UNREACHABLE",
                    "Cannot connect to database. Please check your connection settings.");
        } catch (org.springframework.dao.QueryTimeoutException ex) {
            throw new QueryExecutionException("QUERY_TIMEOUT",
                    "Query timed out. Try simplifying your request.");
        } catch (org.springframework.dao.DataAccessException ex) {
            String safe = sanitizeSqlError(ex.getMessage(), dbType);
            log.error("SQL error | type={} | {}", dbType, ex.getMessage());
            throw new QueryExecutionException("EXECUTION_FAILED", safe);
        }
    }

    /** Circuit breaker fallback — called when CB is open or retries exhausted */
    public List<Map<String, Object>> sqlFallback(JdbcTemplate jdbc, String sql,
                                                   Throwable ex) {
        log.warn("Circuit breaker open / retries exhausted | {}", ex.getMessage());
        throw new QueryExecutionException("CIRCUIT_OPEN",
                "Database is temporarily unavailable. Please try again shortly.");
    }

    private String sanitizeSqlError(String message, String dbType) {
        if (message == null) return dbType + " query failed.";
        String m = message.toLowerCase();
        if (m.contains("unknown column") || m.contains("does not exist"))
            return "Column not found. Check that the column name is correct.";
        if (m.contains("doesn't exist") || m.contains("relation") && m.contains("not exist"))
            return "Table not found.";
        if (m.contains("syntax error") || m.contains("error in your sql"))
            return "SQL syntax error. Try rephrasing your question.";
        if (m.contains("timeout"))
            return "Query timed out.";
        if (m.contains("access denied") || m.contains("permission"))
            return "Permission denied for this query.";
        return dbType + " query failed. Try rephrasing your question.";
    }
}
