package com.queriai.mcp.factory;

import com.queriai.mcp.config.McpProperties;
import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.model.ConnectorSpec;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Creates a HikariCP connection pool for MySQL at runtime.
 *
 * Key differences from the monolith:
 *   MONOLITH: Pool created at startup from static YAML; fixed to 5 known DBs.
 *   THIS:     Pool created on-demand from request payload; any MySQL instance.
 *
 * HikariCP settings:
 *   - readOnly=true            enforced at pool level
 *   - queryTimeout=10s         matches monolith
 *   - maxPoolSize=5            small — each pod gets its own pool per DB
 *   - connectionTestQuery      used for pool validation + ping test
 *   - poolName                 unique per connectorKey for JMX/metrics
 *
 * After creation, a connectivity test (SELECT 1) is run.
 * If it fails, the pool is closed and a ConnectorCreationException is thrown.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MySqlConnectorFactory implements ConnectorFactory {

    private final McpProperties props;

    @Override
    public boolean supports(String dbType) {
        return "MYSQL".equalsIgnoreCase(dbType);
    }

    @Override
    public ManagedConnector create(ConnectorSpec spec) {
        validate(spec);
        log.info("Creating MySQL connector | key={} | url={}",
                spec.getConnectorKey(), spec.getJdbcUrl());

        McpProperties.Hikari hk = props.getHikari();

        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(spec.getJdbcUrl());
        cfg.setUsername(spec.getUsername());
        cfg.setPassword(spec.getPassword());
        cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
        cfg.setPoolName("mcp-mysql-" + spec.getConnectorKey().substring(0, 8));
        cfg.setMaximumPoolSize(hk.getMaxPoolSize());
        cfg.setMinimumIdle(hk.getMinIdle());
        cfg.setConnectionTimeout(hk.getConnectionTimeoutMs());
        cfg.setIdleTimeout(hk.getIdleTimeoutMs());
        cfg.setMaxLifetime(hk.getMaxLifetimeMs());
        cfg.setReadOnly(true);
        cfg.setConnectionTestQuery("SELECT 1");
        // Expose HikariCP metrics to Micrometer
        cfg.setMetricRegistry(null); // injected via MeterRegistry if needed

        HikariDataSource dataSource;
        try {
            dataSource = new HikariDataSource(cfg);
        } catch (Exception ex) {
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "MYSQL",
                    "Failed to create MySQL pool: " + sanitizeError(ex), ex);
        }

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(hk.getQueryTimeoutSeconds());

        // Connectivity test
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
        } catch (Exception ex) {
            dataSource.close();
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "MYSQL",
                    "MySQL connectivity test failed: " + sanitizeError(ex), ex);
        }

        log.info("MySQL connector ready | key={}", spec.getConnectorKey());

        return ManagedConnector.builder()
                .connectorKey(spec.getConnectorKey())
                .dbType("MYSQL")
                .createdAt(Instant.now())
                .jdbcTemplate(jdbc)
                .hikariDataSource(dataSource)
                .allowedTables(parseTables(spec.getAllowedTables()))
                .build();
    }

    private void validate(ConnectorSpec spec) {
        if (spec.getJdbcUrl() == null || spec.getJdbcUrl().isBlank())
            throw new ConnectorCreationException("INVALID_SPEC", "MYSQL",
                    "jdbcUrl is required for MySQL connector");
        if (spec.getUsername() == null || spec.getUsername().isBlank())
            throw new ConnectorCreationException("INVALID_SPEC", "MYSQL",
                    "username is required for MySQL connector");
    }

    private List<String> parseTables(String tables) {
        if (tables == null || tables.isBlank()) return List.of();
        return Arrays.stream(tables.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .toList();
    }

    private String sanitizeError(Exception ex) {
        String m = ex.getMessage();
        if (m == null) return "unknown error";
        // Never expose credentials in error messages
        return m.replaceAll("(?i)password[^,;\\s]*", "password=***")
                .replaceAll("(?i)user[^,;\\s]*",     "user=***");
    }
}
