package com.queriai.mcp.factory;

import lombok.Getter;

/**
 * Thrown when a ConnectorFactory cannot establish a database connection.
 *
 * The errorCode drives the HTTP response status and Kafka error event:
 *   CONNECTION_REFUSED   → DB host unreachable
 *   AUTH_FAILED          → Wrong credentials
 *   INVALID_SPEC         → Missing/invalid fields in ConnectorSpec
 *   DRIVER_ERROR         → JDBC driver issue
 *   UNKNOWN              → Catch-all
 */
@Getter
public class ConnectorCreationException extends RuntimeException {

    private final String errorCode;
    private final String dbType;

    public ConnectorCreationException(String errorCode, String dbType, String message) {
        super(message);
        this.errorCode = errorCode;
        this.dbType    = dbType;
    }

    public ConnectorCreationException(String errorCode, String dbType,
                                      String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.dbType    = dbType;
    }
}
