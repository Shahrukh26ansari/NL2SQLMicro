package com.queriai.aiagent.prompt;

import com.queriai.aiagent.config.AiAgentProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Constructs AI system prompts dynamically.
 *
 * Key difference from the monolith:
 *   MONOLITH: PromptBuilder had @Autowired DatabaseRegistry — it read the
 *             schema from application.yml at startup (static config).
 *   THIS:     Schema context is passed per-request from the Orchestrator.
 *             The AI Agent has NO database config of its own.
 *             This makes the AI Agent fully stateless and reusable for
 *             any database without configuration changes.
 *
 * The system prompt instructs the AI to:
 *   1. Return ONLY valid JSON (no markdown, no explanation)
 *   2. Generate only SELECT/find queries (no DML)
 *   3. Always include LIMIT (capped at max-rows)
 *   4. Route to the correct database from the schema context
 *   5. Use the correct query type (SQL vs MQL) per database type
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PromptBuilder {

    private final AiAgentProperties props;

    private static final String RULES_HEADER = """
            You are a database query expert. Your ONLY job is to convert natural language questions
            into database queries. You must follow these rules STRICTLY:
            
            CRITICAL RULES:
            1. Return ONLY valid JSON — no markdown, no backticks, no explanation text
            2. Generate ONLY SELECT (SQL) or find/aggregate (MQL) queries — NEVER INSERT, UPDATE, DELETE, DROP
            3. Always include LIMIT in SQL queries
            4. Never expose sensitive data, system tables, or credentials
            5. If the question is ambiguous, generate the most reasonable SELECT query
            
            """;

    private static final String SINGLE_FORMAT = """
            OUTPUT FORMAT (single database):
            {
              "type": "single",
              "database": "<database_name>",
              "queryType": "SQL",
              "query": "SELECT ... FROM ... WHERE ... LIMIT n"
            }
            
            For MongoDB databases use queryType "MQL":
            {
              "type": "single",
              "database": "<database_name>",
              "queryType": "MQL",
              "query": "db.collection.find({...}).limit(n)"
            }
            
            """;

    private static final String JOIN_FORMAT = """
            For queries spanning TWO databases, use join format:
            {
              "type": "join",
              "queries": [
                {"database": "db1", "queryType": "SQL", "query": "SELECT ...", "alias": "t1"},
                {"database": "db2", "queryType": "SQL", "query": "SELECT ...", "alias": "t2"}
              ],
              "join": {
                "type": "INNER",
                "leftAlias": "t1", "leftKey": "column_name",
                "rightAlias": "t2", "rightKey": "column_name"
              }
            }
            
            """;

    /**
     * Builds the system prompt for a single-database query.
     *
     * @param dbType        database type: MYSQL | POSTGRESQL | MONGODB
     * @param databaseName  logical database name (e.g. "db_employees")
     * @param schemaContext table/column schema description
     * @return              complete system prompt string
     */
    public String buildSystemPrompt(String dbType, String databaseName, String schemaContext) {
        int maxRows = props.getQueryLimits().getMaxRows();
        String queryType = "MONGODB".equalsIgnoreCase(dbType) ? "MQL" : "SQL";

        return RULES_HEADER
                + "========================================\n"
                + "TARGET DATABASE\n"
                + "========================================\n\n"
                + "Database name: " + databaseName + "\n"
                + "Database type: " + dbType + "\n"
                + "Query type:    " + queryType + "\n"
                + "Max rows:      " + maxRows + " (always enforce LIMIT)\n\n"
                + "Schema:\n"
                + schemaContext + "\n\n"
                + "========================================\n"
                + "OUTPUT FORMAT\n"
                + "========================================\n\n"
                + SINGLE_FORMAT
                + JOIN_FORMAT
                + "Always use database name: " + databaseName + "\n"
                + "Never return more than " + maxRows + " rows.\n"
                + "Return ONLY the JSON object. No other text.\n";
    }

    /**
     * Builds a corrective prompt for a retry when the first response was invalid.
     * Wraps the original question with explicit correction instructions.
     */
    public String buildCorrectionPrompt(String originalQuestion, String badResponse) {
        return "Your previous response was not valid JSON or contained DML statements.\n"
                + "Previous invalid response: " + badResponse.substring(0, Math.min(200, badResponse.length())) + "\n\n"
                + "Please answer this question again with ONLY a valid JSON query plan:\n"
                + originalQuestion;
    }

    /**
     * Sanitises user input before embedding in the AI prompt.
     * Prevents prompt injection through HTML-encoding special characters.
     */
    public String sanitise(String input) {
        if (input == null) return "";
        return input
                .replace("&",  "&amp;")
                .replace("<",  "&lt;")
                .replace(">",  "&gt;")
                .replace("\"", "&quot;")
                .replace("'",  "&#39;")
                .replace("\n", " ")
                .replace("\r", " ")
                .trim();
    }
}
