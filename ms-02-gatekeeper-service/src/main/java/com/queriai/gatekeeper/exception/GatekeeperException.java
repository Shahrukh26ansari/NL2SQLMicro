package com.queriai.gatekeeper.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Thrown by any validator or filter in the Gatekeeper pipeline.
 *
 * Each violation has an errorCode, a user-facing message, and an
 * HTTP status. The global exception handler maps this to the standard
 * GatekeeperErrorResponse JSON body.
 *
 * Error codes and their HTTP status:
 *   EMPTY_QUERY           → 400 Bad Request
 *   QUERY_TOO_SHORT       → 400 Bad Request
 *   QUERY_TOO_LONG        → 400 Bad Request
 *   INVALID_PROVIDER      → 400 Bad Request
 *   INVALID_DATABASE      → 400 Bad Request
 *   SECURITY_VIOLATION    → 403 Forbidden
 *   RATE_LIMIT_EXCEEDED   → 429 Too Many Requests
 */
@Getter
public class GatekeeperException extends RuntimeException {

    private final String     errorCode;
    private final HttpStatus httpStatus;
    private final Long       retryAfterSeconds;  // non-null only for RATE_LIMIT_EXCEEDED

    public GatekeeperException(String errorCode, String message, HttpStatus httpStatus) {
        super(message);
        this.errorCode         = errorCode;
        this.httpStatus        = httpStatus;
        this.retryAfterSeconds = null;
    }

    public GatekeeperException(String errorCode, String message,
                                HttpStatus httpStatus, long retryAfterSeconds) {
        super(message);
        this.errorCode         = errorCode;
        this.httpStatus        = httpStatus;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    // ── Factory methods ───────────────────────────────────────────────────────

    public static GatekeeperException emptyQuery() {
        return new GatekeeperException("EMPTY_QUERY",
                "Query must not be empty.", HttpStatus.BAD_REQUEST);
    }

    public static GatekeeperException tooShort(int min) {
        return new GatekeeperException("QUERY_TOO_SHORT",
                "Query must be at least " + min + " characters.", HttpStatus.BAD_REQUEST);
    }

    public static GatekeeperException tooLong(int max) {
        return new GatekeeperException("QUERY_TOO_LONG",
                "Query exceeds the maximum length of " + max + " characters.",
                HttpStatus.BAD_REQUEST);
    }

    public static GatekeeperException invalidProvider(String provider, java.util.List<String> allowed) {
        return new GatekeeperException("INVALID_PROVIDER",
                "Unknown AI provider '" + provider + "'. Allowed: " + allowed,
                HttpStatus.BAD_REQUEST);
    }

    public static GatekeeperException invalidDatabase(String db, java.util.List<String> allowed) {
        return new GatekeeperException("INVALID_DATABASE",
                "Unknown database '" + db + "'. Allowed: " + allowed,
                HttpStatus.BAD_REQUEST);
    }

    public static GatekeeperException securityViolation(String detail) {
        return new GatekeeperException("SECURITY_VIOLATION",
                "This query was flagged by the security layer and cannot be processed. " + detail,
                HttpStatus.FORBIDDEN);
    }

    public static GatekeeperException rateLimitExceeded(long retryAfterSeconds) {
        return new GatekeeperException("RATE_LIMIT_EXCEEDED",
                "You have exceeded the allowed request rate. Please wait before retrying.",
                HttpStatus.TOO_MANY_REQUESTS, retryAfterSeconds);
    }
}
