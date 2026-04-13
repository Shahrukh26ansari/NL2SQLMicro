package com.queriai.mcp.factory;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.queriai.mcp.config.McpProperties;
import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.model.ConnectorSpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Creates a MongoClient at runtime for MongoDB.
 *
 * Key differences from the monolith:
 *   MONOLITH: MongoClients.create(uri) at startup, no timeout config.
 *   THIS:     Full MongoClientSettings with connection/socket timeouts.
 *
 * Safety:
 *   - serverSelectionTimeout: 5s (fail fast if mongo unreachable)
 *   - socketTimeout: queryTimeout from config
 *   - connectTimeout: 5s
 *   - maxConnectionIdleTime: 30min (matches Hazelcast TTL)
 *
 * Connectivity test: runs "ping" command on the target database.
 * If it fails the client is closed and ConnectorCreationException thrown.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoDbConnectorFactory implements ConnectorFactory {

    private final McpProperties props;

    @Override
    public boolean supports(String dbType) {
        return "MONGODB".equalsIgnoreCase(dbType);
    }

    @Override
    public ManagedConnector create(ConnectorSpec spec) {
        validate(spec);
        log.info("Creating MongoDB connector | key={}", spec.getConnectorKey());

        int timeoutSec = props.getHikari().getQueryTimeoutSeconds();

        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(spec.getMongoUri()))
                .applyToSocketSettings(b -> b
                        .connectTimeout(5, TimeUnit.SECONDS)
                        .readTimeout(timeoutSec, TimeUnit.SECONDS))
                .applyToClusterSettings(b -> b
                        .serverSelectionTimeout(5, TimeUnit.SECONDS))
                .applyToConnectionPoolSettings(b -> b
                        .maxConnectionIdleTime(
                                props.getConnectorPool().getTtlMinutes(),
                                TimeUnit.MINUTES)
                        .maxSize(5)
                        .minSize(1))
                .build();

        MongoClient mongoClient;
        try {
            mongoClient = MongoClients.create(settings);
        } catch (Exception ex) {
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "MONGODB",
                    "Failed to create MongoClient: " + ex.getMessage(), ex);
        }

        // Connectivity ping
        try {
            String dbName = spec.getMongoDatabaseName();
            mongoClient.getDatabase(dbName)
                       .runCommand(new Document("ping", 1));
        } catch (MongoException ex) {
            mongoClient.close();
            throw new ConnectorCreationException(
                    "CONNECTION_REFUSED", "MONGODB",
                    "MongoDB ping failed: " + ex.getMessage(), ex);
        }

        log.info("MongoDB connector ready | key={} | db={}",
                spec.getConnectorKey(), spec.getMongoDatabaseName());

        return ManagedConnector.builder()
                .connectorKey(spec.getConnectorKey())
                .dbType("MONGODB")
                .createdAt(Instant.now())
                .mongoClient(mongoClient)
                .mongoDatabaseName(spec.getMongoDatabaseName())
                .allowedTables(List.of())    // MongoDB has no table whitelist
                .build();
    }

    private void validate(ConnectorSpec spec) {
        if (spec.getMongoUri() == null || spec.getMongoUri().isBlank())
            throw new ConnectorCreationException("INVALID_SPEC", "MONGODB",
                    "mongoUri is required for MongoDB connector");
        if (spec.getMongoDatabaseName() == null || spec.getMongoDatabaseName().isBlank())
            throw new ConnectorCreationException("INVALID_SPEC", "MONGODB",
                    "mongoDatabaseName is required for MongoDB connector");
    }
}
