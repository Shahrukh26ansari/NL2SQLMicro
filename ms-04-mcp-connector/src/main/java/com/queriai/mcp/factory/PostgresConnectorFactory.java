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
 * Creates a HikariCP connection pool for PostgreSQL at runtime.
 *
 * PostgreSQL-specific tuning vs MySQL factory:
 *   - Driver: org.postgresql.Driver
 *   - Ping query: SELECT 1  (same — PG supports it)
 *   - Socket timeout added as JDBC URL param if not already present
 *
 * The factory validates the JDBC URL starts with "jdbc:postgresql://"
 * to prevent URL injection attacks (e.g. passing a MySQL URL to this factory).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostgresConnectorFactory implements ConnectorFactory {

    private final McpProperties props;

    @Override
    public boolean supports(String dbType) {
        return "POSTGRESQL".equalsIgnoreCase(dbType);
    }

    @Override
    public ManagedConnector create(ConnectorSpec spec) {
        validate(spec);
        log.info("Creating PostgreSQL connector | key={} | url={}",
                spec.getConnectorKey(), spec.getJdbcUrl());

        McpProperties.Hikari hk = props.getHikari();

        // Inject socketTimeout if not already in URL
        String jdbcUrl = injectSocketTimeout(spec.getJdbcUrl(), hk.getQueryTimeoutSeconds());

        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(jdbcUrl);
        cfg.setUsername(spec.getUsername());
        cfg.setPassword(spec.getPassword());
        cfg.setDriverClassName("org.postgresql.Driver");
        cfg.setPoolName("mcp-pg-" + spec.getConnectorKey().substring(0, 8));
        cfg.setMaximumPoolSize(hk.getMaxPoolSize());
        cfg.setMinimumIdle(hk.getMinIdle());
        cfg.setConnectionTimeout(hk.getConnectionTimeoutMs());
        cfg.setIdleTimeout(hk.getIdleTimeoutMs());
        cfg.setMaxLifetime(hk.getMaxLifetimeMs());
        cfg.setReadOnly(true);
        cfg.setConnectionTestQuery("SELECT 1");

        HikariDataSource dataSource;
        try {
            dataSource = new HikariDataSource(cfg);
        } catch (Exception ex) {
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "POSTGRESQL",
                    "Failed to create PostgreSQL pool: " + ex.getMessage(), ex);
        }

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(hk.getQueryTimeoutSeconds());

        // Connectivity test
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
        } catch (Exception ex) {
            dataSource.close();
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "POSTGRESQL",
                    "PostgreSQL connectivity test failed: " + ex.getMessage(), ex);
        }

        log.info("PostgreSQL connector ready | key={}", spec.getConnectorKey());

        return ManagedConnector.builder()
                .connectorKey(spec.getConnectorKey())
                .dbType("POSTGRESQL")
                .createdAt(Instant.now())
                .jdbcTemplate(jdbc)
                .hikariDataSource(dataSource)
                .allowedTables(parseTables(spec.getAllowedTables()))
                .build();
    }

    private void validate(ConnectorSpec spec) {
        if (spec.getJdbcUrl() == null || !spec.getJdbcUrl().startsWith("jdbc:postgresql://"))
            throw new ConnectorCreationException("INVALID_SPEC", "POSTGRESQL",
                    "jdbcUrl must start with jdbc:postgresql://");
        if (spec.getUsername() == null || spec.getUsername().isBlank())
            throw new ConnectorCreationException("INVALID_SPEC", "POSTGRESQL",
                    "username is required for PostgreSQL connector");
    }

    private String injectSocketTimeout(String url, int timeoutSeconds) {
        if (url.contains("socketTimeout")) return url;
        String sep = url.contains("?") ? "&" : "?";
        return url + sep + "socketTimeout=" + timeoutSeconds;
    }

    private List<String> parseTables(String tables) {
        if (tables == null || tables.isBlank()) return List.of();
        return Arrays.stream(tables.split(","))
                .map(String::trim).filter(s -> !s.isBlank()).toList();
    }
}
