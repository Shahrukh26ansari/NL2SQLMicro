package com.queriai.gatekeeper.service;


import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.queriai.gatekeeper.config.GatekeeperProperties;
import com.queriai.gatekeeper.exception.GatekeeperException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.Refill;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.grid.hazelcast.HazelcastProxyManager;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Distributed per-user (or per-IP) rate limiter.
 *
 * Uses Bucket4j with a Hazelcast-backed ProxyManager so that rate-limit
 * state is consistent across all Gatekeeper pod replicas.
 *
 * Rate-limit key precedence:
 *   1. userId from JWT (X-User-Id header, injected by API Gateway)
 *   2. clientIp  (X-Forwarded-For, fallback for unauthenticated requests)
 *
 * Configuration (from GatekeeperProperties, @RefreshScope):
 *   capacity:             60 tokens (burst)
 *   refillTokens:         60 tokens per minute (greedy)
 *   refillPeriodMinutes:  1
 *
 * On limit exceeded:
 *   Throws GatekeeperException.rateLimitExceeded(retryAfterSeconds)
 *   The exception handler sets the Retry-After HTTP response header.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimitService {

    private static final String BUCKET_MAP = "gatekeeper-rate-buckets";

    private final HazelcastInstance    hz;
    private final GatekeeperProperties props;

    private ProxyManager<String> proxyManager;

    @PostConstruct
    void init() {
        IMap<String, byte[]> map = hz.getMap(BUCKET_MAP);
        proxyManager = new HazelcastProxyManager<>(map);
    }

    /**
     * Checks the rate limit for the given key and consumes one token.
     *
     * @param rateLimitKey  userId or clientIp
     * @throws GatekeeperException if the bucket is exhausted
     */
    public void checkAndConsume(String rateLimitKey) {
        GatekeeperProperties.RateLimit rl = props.getRateLimit();

        BucketConfiguration config = BucketConfiguration.builder()
                .addLimit(Bandwidth.classic(
                        rl.getCapacity(),
                        Refill.greedy(rl.getRefillTokens(),
                                Duration.ofMinutes(rl.getRefillPeriodMinutes()))))
                .build();

        Bucket bucket = proxyManager.builder()
                .build(rateLimitKey, () -> config);

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

        if (!probe.isConsumed()) {
            long retryAfter = probe.getNanosToWaitForRefill() / 1_000_000_000L;
            log.warn("Rate limit exceeded | key={} | retryAfter={}s", rateLimitKey, retryAfter);
            throw GatekeeperException.rateLimitExceeded(retryAfter);
        }

        log.debug("Rate limit OK | key={} | remaining={}",
                rateLimitKey, probe.getRemainingTokens());
    }

    /**
     * Resolves the rate-limit key: userId if present, otherwise clientIp.
     */
    public String resolveKey(String userId, String clientIp) {
        if (userId != null && !userId.isBlank()) return "user:" + userId;
        if (clientIp != null && !clientIp.isBlank()) return "ip:" + clientIp;
        return "unknown";
    }
}
