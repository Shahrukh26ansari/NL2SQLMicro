package com.queriai.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QueryAI – Auth Service  (Microservice #9)
 *
 * Handles all authentication and authorisation for the platform.
 *
 * ── Features ────────────────────────────────────────────────────────────
 *
 *  1. USER MANAGEMENT
 *     - Users stored in MySQL with BCrypt-hashed passwords
 *     - Three roles: ADMIN | ANALYST | USER
 *     - User enable/disable and account locking
 *     - Flyway-managed schema with seed data at startup
 *
 *  2. JWT TOKEN ISSUANCE
 *     - POST /api/auth/login  → issues access token (24h) + refresh token (7d)
 *     - Claims: sub (userId), username, role, iat, exp
 *     - HMAC-SHA256 signed with configurable secret
 *
 *  3. TOKEN REFRESH
 *     - POST /api/auth/refresh  → validates refresh token, issues new access token
 *     - Refresh tokens stored (hashed) in MySQL for revocation support
 *     - Old refresh token invalidated on each refresh (rotation)
 *
 *  4. LOGOUT
 *     - POST /api/auth/logout  → revokes the refresh token
 *     - Access tokens expire naturally (stateless JWT)
 *
 *  5. TOKEN VALIDATION
 *     - POST /api/auth/validate  → validates token, returns claims
 *     - Called by API Gateway's JwtAuthFilter for inter-service validation
 *
 *  6. ADMIN USER MANAGEMENT
 *     - POST /api/auth/users   → create user (ADMIN only)
 *     - GET  /api/auth/users   → list users (ADMIN only)
 *     - PUT  /api/auth/users/{id}/disable → disable user (ADMIN only)
 *
 *  7. AUDIT EVENTS
 *     - Every login attempt, logout, and token refresh is published to Kafka
 *     - Consumed by the Audit Service and stored in login_events table
 *
 * ── Security design ──────────────────────────────────────────────────────
 *   - Stateless service — no server-side session
 *   - Passwords never logged or returned in responses
 *   - Refresh tokens stored as SHA-256 hashes (raw token never persisted)
 *   - Failed login attempts are tracked for account locking (future work)
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AuthServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
