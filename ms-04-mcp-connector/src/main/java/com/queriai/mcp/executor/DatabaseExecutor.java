package com.queriai.mcp.executor;

import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.exception.QueryExecutionException;
import com.queriai.mcp.validator.SqlSafetyValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Routes execution to the correct executor based on connector type.
 *
 * This is the execution-time equivalent of ConnectorFactoryRouter.
 * It delegates to:
 *   SqlQueryExecutor    → MySQL and PostgreSQL (JdbcTemplate-based)
 *   MongoQueryExecutor  → MongoDB (MQL-based)
 *
 * SQL validation is applied here for all SQL-type connectors.
 * MongoDB MQL parsing is handled in MongoQueryExecutor.
 *
 * Returns the raw row list. Wrapping into QueryExecutionResult
 * is done in McpConnectorService (the orchestrating service layer).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabaseExecutor {

    private final SqlQueryExecutor   sqlExecutor;
    private final MongoQueryExecutor mongoExecutor;
    private final SqlSafetyValidator validator;

    /**
     * Executes the given query against the connector's database.
     *
     * @param connector  live, pooled ManagedConnector
     * @param query      AI-generated SQL or MQL
     * @return           sanitised SQL (after LIMIT injection etc.)
     *                   and raw result rows
     */
    public ExecutionOutcome execute(ManagedConnector connector, String query) {

        if (connector.isSql()) {
            return executeSql(connector, query);
        } else if (connector.isMongo()) {
            return executeMongo(connector, query);
        }

        throw new QueryExecutionException("UNSUPPORTED_CONNECTOR",
                "Connector type is neither SQL nor MongoDB: " + connector.getDbType());
    }

    private ExecutionOutcome executeSql(ManagedConnector connector, String query) {
        // Validate SQL before touching the database
        SqlSafetyValidator.Result validation =
                validator.validate(query, connector.getAllowedTables());

        if (!validation.ok()) {
            log.warn("SQL validation failed | code={} | detail={}",
                    validation.code(), validation.detail());
            throw new QueryExecutionException(validation.code(), validation.detail());
        }

        String safeQuery = validation.sql();
        log.debug("Executing SQL | type={} | query={}", connector.getDbType(), safeQuery);

        List<Map<String, Object>> rows = sqlExecutor.execute(
                connector.getJdbcTemplate(), safeQuery, connector.getDbType());

        return new ExecutionOutcome(rows, safeQuery);
    }

    private ExecutionOutcome executeMongo(ManagedConnector connector, String mql) {
        log.debug("Executing MQL | query={}", mql);

        List<Map<String, Object>> rows = mongoExecutor.execute(
                connector.getMongoClient(),
                connector.getMongoDatabaseName(),
                mql);

        return new ExecutionOutcome(rows, mql);
    }

    public record ExecutionOutcome(
            List<Map<String, Object>> rows,
            String executedQuery            // may differ from input after safety rewriting
    ) {}
}
