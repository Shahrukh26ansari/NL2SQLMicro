package com.queriai.auth.security;

import com.queriai.auth.config.AuthProperties;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * JWT Service — generates and validates access and refresh tokens.
 *
 * Access token claims:
 *   sub      → userId (Long as String)
 *   username → login username
 *   role     → ADMIN | ANALYST | USER
 *   type     → "access"
 *   jti      → unique token ID (for future revocation)
 *   iat, exp → standard claims
 *
 * Refresh token claims:
 *   sub      → userId
 *   type     → "refresh"
 *   jti      → unique token ID (stored as hash in DB for revocation)
 *
 * The raw refresh token string is returned to the client and stored
 * as a SHA-256 hash in the database — the raw value is never persisted.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtService {

    private final AuthProperties props;
    private SecretKey signingKey;

    @PostConstruct
    void init() {
        signingKey = Keys.hmacShaKeyFor(
                props.getJwt().getSecret().getBytes(StandardCharsets.UTF_8));
    }

    // ── Token generation ──────────────────────────────────────────────────────

    public String generateAccessToken(Long userId, String username, String role) {
        Date now    = new Date();
        Date expiry = new Date(now.getTime() + props.getJwt().getAccessExpiryMs());

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("role",     role)
                .claim("type",     "access")
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    public String generateRefreshToken(Long userId) {
        Date now    = new Date();
        Date expiry = new Date(now.getTime() + props.getJwt().getRefreshExpiryMs());

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("type", "refresh")
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    // ── Token validation ──────────────────────────────────────────────────────

    public Optional<Claims> validateAndExtract(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return Optional.of(claims);
        } catch (ExpiredJwtException ex) {
            log.debug("Token expired | sub={}", ex.getClaims().getSubject());
        } catch (UnsupportedJwtException | MalformedJwtException ex) {
            log.debug("Token malformed | {}", ex.getMessage());
        } catch (SecurityException ex) {
            log.warn("Token signature invalid");
        } catch (IllegalArgumentException ex) {
            log.debug("Token argument invalid");
        }
        return Optional.empty();
    }

    public boolean isAccessToken(Claims claims) {
        return "access".equals(claims.get("type", String.class));
    }

    public boolean isRefreshToken(Claims claims) {
        return "refresh".equals(claims.get("type", String.class));
    }

    /** Hashes a refresh token for secure storage (SHA-256) */
    public String hashToken(String token) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public long getRefreshExpiryMs() {
        return props.getJwt().getRefreshExpiryMs();
    }
}
