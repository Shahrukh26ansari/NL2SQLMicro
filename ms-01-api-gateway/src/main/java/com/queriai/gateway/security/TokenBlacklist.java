package com.queriai.gateway.security;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * Distributed JWT Blacklist backed by Hazelcast.
 *
 * When a user logs out or an admin revokes a token:
 *   1. Auth Service calls POST /api/auth/revoke
 *   2. Token SHA-256 hash stored in Hazelcast IMap with TTL = remaining token lifetime
 *   3. All Gateway pods share the same Hazelcast cluster — revocation is instant cluster-wide
 *
 * Fail-open: if Hazelcast is unreachable, revocation check is skipped (logs warning).
 * Stores hash of token, never the raw token, to prevent data leakage in cluster.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenBlacklist {

    private static final String MAP_NAME = "gateway-jwt-blacklist";

    private final HazelcastInstance hazelcastInstance;

    /**
     * Returns true if the token has been explicitly revoked.
     * O(1) Hazelcast IMap lookup.
     */
    public boolean isRevoked(String token) {
        try {
            IMap<String, Boolean> blacklist = hazelcastInstance.getMap(MAP_NAME);
            return Boolean.TRUE.equals(blacklist.get(hash(token)));
        } catch (Exception ex) {
            // Fail open — do not block all requests if Hazelcast is briefly unavailable
            log.warn("Blacklist check failed (non-critical, failing open): {}", ex.getMessage());
            return false;
        }
    }

    /**
     * Revokes a token for the remainder of its TTL.
     *
     * @param token      raw JWT string
     * @param ttlSeconds remaining seconds until the token would expire naturally
     */
    public void revoke(String token, long ttlSeconds) {
        try {
            IMap<String, Boolean> blacklist = hazelcastInstance.getMap(MAP_NAME);
            blacklist.put(hash(token), true, ttlSeconds, TimeUnit.SECONDS);
            log.info("Token revoked | hash={}...", hash(token).substring(0, 8));
        } catch (Exception ex) {
            log.error("Failed to revoke token in blacklist: {}", ex.getMessage());
            throw new RuntimeException("Token revocation failed", ex);
        }
    }

    private String hash(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new RuntimeException("SHA-256 unavailable", ex);
        }
    }
}
