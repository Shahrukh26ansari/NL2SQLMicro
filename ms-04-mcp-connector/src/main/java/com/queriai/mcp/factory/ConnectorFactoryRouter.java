package com.queriai.mcp.factory;

import com.queriai.mcp.connector.ManagedConnector;
import com.queriai.mcp.model.ConnectorSpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Routes a ConnectorSpec to the correct ConnectorFactory implementation.
 *
 * Extensibility:
 *   New databases are supported by adding a @Component ConnectorFactory bean.
 *   Spring injects ALL ConnectorFactory beans via the List constructor.
 *   No switch/if-else, no registration step. Just implement + annotate.
 *
 * Mirrors exactly the Strategy Pattern from the monolith's ExecutionWorkerAgent
 * (where List<DatabaseStrategy> strategies was injected), but now in the Factory
 * layer — responsible for CREATING connectors, not executing queries.
 */
@Slf4j
@Component
public class ConnectorFactoryRouter {

    private final List<ConnectorFactory> factories;

    public ConnectorFactoryRouter(List<ConnectorFactory> factories) {
        this.factories = factories;
        log.info("ConnectorFactoryRouter initialised with {} factories: {}",
                factories.size(),
                factories.stream()
                         .map(f -> f.getClass().getSimpleName())
                         .toList());
    }

    /**
     * Creates a connector for the given spec using the appropriate factory.
     *
     * @param spec  runtime connection specification
     * @return      ready-to-use ManagedConnector
     * @throws ConnectorCreationException if no factory supports the dbType
     *                                    or if connection fails
     */
    public ManagedConnector create(ConnectorSpec spec) {
        return factories.stream()
                .filter(f -> f.supports(spec.getDbType()))
                .findFirst()
                .orElseThrow(() -> new ConnectorCreationException(
                        "UNSUPPORTED_DB_TYPE", spec.getDbType(),
                        "No connector factory registered for dbType: " + spec.getDbType()
                        + ". Supported types: "
                        + factories.stream()
                                   .map(f -> f.getClass().getSimpleName())
                                   .toList()))
                .create(spec);
    }

    /** Returns all supported dbType identifiers (for /api/mcp/supported-databases). */
    public List<String> supportedTypes() {
        return List.of("MYSQL", "POSTGRESQL", "MONGODB");
    }
}
