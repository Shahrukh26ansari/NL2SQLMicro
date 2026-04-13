package com.queriai.mcp.executor;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import com.queriai.mcp.exception.QueryExecutionException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes MongoDB MQL queries produced by the AI layer.
 *
 * Evolved from the monolith's MongoStrategy with these improvements:
 *   1. Resilience4j @CircuitBreaker — opens on repeated Mongo failures
 *   2. Explicit max-document guard (MAX_DOCS) applied to every operation
 *   3. Distinct field query support added
 *   4. Cleaner pattern matching with named capture groups
 *   5. ObjectId → String conversion for JSON-safe results
 *
 * Supported MQL patterns (produced by AI prompt templates):
 *   db.collection.find({filter}).sort({field:1}).limit(n)
 *   db.collection.find({filter}, {projection}).sort({}).limit(n)
 *   db.collection.aggregate([...pipeline...])
 *   db.collection.countDocuments({filter})
 *   db.collection.distinct("field", {filter})
 *
 * All patterns have a hard MAX_DOCS ceiling regardless of the query.
 */
@Slf4j
@Component
public class MongoQueryExecutor {

    private static final int MAX_DOCS = 1000;

    // ── Patterns ────────────────────────────────────────────────────────────
    private static final Pattern FIND_PAT = Pattern.compile(
            "db\\.(\\w+)\\.find\\((.*)\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final Pattern AGG_PAT = Pattern.compile(
            "db\\.(\\w+)\\.aggregate\\((.*)\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final Pattern COUNT_PAT = Pattern.compile(
            "db\\.(\\w+)\\.countDocuments\\((.*)\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final Pattern DISTINCT_PAT = Pattern.compile(
            "db\\.(\\w+)\\.distinct\\(\"(\\w+)\"(?:,\\s*(.*))?\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final Pattern LIMIT_PAT = Pattern.compile(
            "\\.limit\\((\\d+)\\)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SORT_PAT = Pattern.compile(
            "\\.sort\\((.+?)\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    // ── Public entry point ───────────────────────────────────────────────────

    @CircuitBreaker(name = "mongodb-cb", fallbackMethod = "mongoFallback")
    public List<Map<String, Object>> execute(MongoClient client,
                                              String databaseName,
                                              String mql) {
        log.debug("Mongo execute | db={} | mql={}", databaseName, mql);

        MongoDatabase db = client.getDatabase(databaseName);
        List<Map<String, Object>> result = dispatch(mql, db);

        log.info("Mongo executed ✓ | db={} | docs={}", databaseName, result.size());
        return result;
    }

    // ── Dispatch ─────────────────────────────────────────────────────────────

    private List<Map<String, Object>> dispatch(String mql, MongoDatabase db) {
        Matcher m;

        // 1. find()
        m = FIND_PAT.matcher(mql);
        if (m.find()) return executeFind(m, mql, db);

        // 2. aggregate()
        m = AGG_PAT.matcher(mql);
        if (m.find()) return executeAggregate(m, mql, db);

        // 3. countDocuments()
        m = COUNT_PAT.matcher(mql);
        if (m.find()) return executeCount(m, db);

        // 4. distinct()
        m = DISTINCT_PAT.matcher(mql);
        if (m.find()) return executeDistinct(m, db);

        throw new QueryExecutionException("UNSUPPORTED_MQL",
                "Unsupported MongoDB operation. Supported: find, aggregate, " +
                "countDocuments, distinct");
    }

    // ── find() ────────────────────────────────────────────────────────────────

    private List<Map<String, Object>> executeFind(Matcher m, String fullMql,
                                                    MongoDatabase db) {
        String collection = m.group(1);
        String args       = m.group(2).trim();

        // Split arguments: find(filter) or find(filter, projection)
        String filterStr     = firstArg(args);
        String projectionStr = secondArg(args);

        Document filter = parseDoc(filterStr, "{}");
        int limit       = Math.min(extractLimit(fullMql), MAX_DOCS);

        var cursor = db.getCollection(collection).find(filter);

        if (!projectionStr.isBlank()) {
            try { cursor.projection(Document.parse(projectionStr)); }
            catch (Exception ex) { log.warn("Invalid projection — ignored: {}", ex.getMessage()); }
        }

        Matcher sortMatcher = SORT_PAT.matcher(fullMql);
        if (sortMatcher.find()) {
            try { cursor.sort(Document.parse(sortMatcher.group(1))); }
            catch (Exception ex) { log.warn("Invalid sort — ignored: {}", ex.getMessage()); }
        }

        cursor.limit(limit);

        List<Map<String, Object>> rows = new ArrayList<>();
        cursor.forEach(doc -> rows.add(docToMap(doc)));
        return rows;
    }

    // ── aggregate() ───────────────────────────────────────────────────────────

    private List<Map<String, Object>> executeAggregate(Matcher m, String fullMql,
                                                         MongoDatabase db) {
        String collection  = m.group(1);
        String pipelineStr = m.group(2).trim();

        List<Document> stages = parsePipeline(pipelineStr);

        // Add $limit stage if not already present in pipeline
        boolean hasLimit = stages.stream()
                .anyMatch(doc -> doc.containsKey("$limit"));
        if (!hasLimit) {
            int limit = Math.min(extractLimit(fullMql), MAX_DOCS);
            stages.add(new Document("$limit", limit));
        } else {
            // Clamp existing $limit
            stages.replaceAll(doc -> {
                if (doc.containsKey("$limit")) {
                    int existing = doc.getInteger("$limit", MAX_DOCS);
                    return new Document("$limit", Math.min(existing, MAX_DOCS));
                }
                return doc;
            });
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        db.getCollection(collection)
          .aggregate(stages)
          .forEach(doc -> rows.add(docToMap(doc)));
        return rows;
    }

    // ── countDocuments() ──────────────────────────────────────────────────────

    private List<Map<String, Object>> executeCount(Matcher m, MongoDatabase db) {
        String collection = m.group(1);
        String filterStr  = m.group(2).trim();
        Document filter   = parseDoc(filterStr, "{}");
        long count        = db.getCollection(collection).countDocuments(filter);
        return List.of(Map.of("count", count));
    }

    // ── distinct() ────────────────────────────────────────────────────────────

    private List<Map<String, Object>> executeDistinct(Matcher m, MongoDatabase db) {
        String collection = m.group(1);
        String field      = m.group(2);
        String filterStr  = m.group(3) != null ? m.group(3).trim() : "{}";
        Document filter   = parseDoc(filterStr, "{}");

        List<Map<String, Object>> rows = new ArrayList<>();
        db.getCollection(collection)
          .distinct(field, filter, Object.class)
          .into(new ArrayList<>())
          .stream()
          .limit(MAX_DOCS)
          .forEach(val -> rows.add(Map.of(field, val != null ? val.toString() : "")));
        return rows;
    }

    // ── Circuit breaker fallback ──────────────────────────────────────────────

    public List<Map<String, Object>> mongoFallback(MongoClient client,
                                                     String databaseName,
                                                     String mql,
                                                     Throwable ex) {
        log.warn("MongoDB circuit breaker open | db={} | {}", databaseName, ex.getMessage());
        throw new QueryExecutionException("CIRCUIT_OPEN",
                "MongoDB is temporarily unavailable. Please try again shortly.");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private List<Document> parsePipeline(String pipelineStr) {
        List<Document> stages = new ArrayList<>();
        try {
            // Wrap array in an object so Document.parse can handle it
            Document wrapper = Document.parse("{\"p\":" + pipelineStr + "}");
            @SuppressWarnings("unchecked")
            List<Document> parsed = (List<Document>) wrapper.get("p");
            if (parsed != null) stages.addAll(parsed);
        } catch (Exception ex) {
            log.warn("Failed to parse aggregation pipeline: {}", ex.getMessage());
        }
        return stages;
    }

    private int extractLimit(String mql) {
        Matcher m = LIMIT_PAT.matcher(mql);
        return m.find() ? Integer.parseInt(m.group(1)) : 100;
    }

    private Document parseDoc(String str, String fallback) {
        if (str == null || str.isBlank()) return Document.parse(fallback);
        try { return Document.parse(str); }
        catch (Exception ex) { return Document.parse(fallback); }
    }

    /** Extracts the first argument from a comma-delimited arguments string */
    private String firstArg(String args) {
        if (args == null || args.isBlank()) return "{}";
        int depth = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
            else if (c == ',' && depth == 0) return args.substring(0, i).trim();
        }
        return args.trim();
    }

    /** Extracts the second argument (projection) — returns blank if none */
    private String secondArg(String args) {
        if (args == null || args.isBlank()) return "";
        int depth = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
            else if (c == ',' && depth == 0) return args.substring(i + 1).trim();
        }
        return "";
    }

    /** Converts a BSON Document to a plain String-keyed map, safe for JSON. */
    private Map<String, Object> docToMap(Document doc) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : doc.entrySet()) {
            Object val = entry.getValue();
            // Convert ObjectId and other BSON types to strings
            row.put(entry.getKey(), val != null ? val.toString() : null);
        }
        return row;
    }
}
