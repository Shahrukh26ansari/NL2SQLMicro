package com.queriai.gateway.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

/**
 * Stateless JWT validator — the Gateway only parses tokens, never issues them.
 * Token issuance lives in the Auth Service.
 *
 * Expected claims:  sub (userId) | roles | iat | exp
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtUtil {

    private final GatewayProperties props;
    private SecretKey signingKey;

    @PostConstruct
    void init() {
        byte[] keyBytes = props.getJwt().getSecret().getBytes(StandardCharsets.UTF_8);
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    /** Validates + parses token; returns empty on any failure. */
    public Optional<Claims> validateAndExtract(String token) {
        try {
            Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

            if (claims.getExpiration().before(new Date())) {
                log.debug("JWT expired | sub={}", claims.getSubject());
                return Optional.empty();
            }
            return Optional.of(claims);

        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT invalid: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    /** Strips "Bearer " prefix; returns empty if header is absent/malformed. */
    public Optional<String> extractBearer(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return Optional.of(authHeader.substring(7).trim());
        }
        return Optional.empty();
    }
}
