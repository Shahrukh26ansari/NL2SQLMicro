package com.queriai.gateway.config;


import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.ratelimit.AbstractRateLimiter;
import org.springframework.cloud.gateway.route.RouteDefinitionRouteLocator;
import org.springframework.cloud.gateway.support.ConfigurationService;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Adapts Bucket4j's Hazelcast ProxyManager to Spring Cloud Gateway's
 * RateLimiter<String> interface.
 * <p>
 * Response headers set on every request:
 * X-RateLimit-Remaining  – tokens left in this window
 * X-RateLimit-Burst-Capacity – max burst
 * X-RateLimit-Replenish-Rate – tokens/minute
 * Retry-After             – seconds until next token (only when blocked)
 */
@Slf4j

public class Bucket4jHazelcastRateLimiter extends AbstractRateLimiter<String> {

    private final ProxyManager<String> proxyManager;
    private final BucketConfiguration  bucketConfig;

    public Bucket4jHazelcastRateLimiter(
            ProxyManager<String> proxyManager,
            BucketConfiguration bucketConfig,
            ConfigurationService configurationService) {

        super(String.class,
                "bucket4j-hazelcast-rate-limiter",
                configurationService);

        this.proxyManager = proxyManager;
        this.bucketConfig = bucketConfig;
    }

    @Override
    public Mono<Response> isAllowed(String routeId, String key) {
        return Mono.fromCallable(() -> {
            // Lazy-create bucket for this IP
            Bucket bucket = proxyManager.builder()
                    .build(key, () -> bucketConfig);

            ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

            Map<String, String> headers = new HashMap<>();
            headers.put("X-RateLimit-Remaining",
                    String.valueOf(probe.getRemainingTokens()));
            headers.put("X-RateLimit-Burst-Capacity",
                    String.valueOf(bucketConfig.getBandwidths()[0].getCapacity()));
            headers.put("X-RateLimit-Replenish-Rate",
                    String.valueOf(bucketConfig.getBandwidths()[0].getRefillTokens()));

            if (!probe.isConsumed()) {
                long waitSeconds = probe.getNanosToWaitForRefill() / 1_000_000_000L;
                headers.put("Retry-After", String.valueOf(waitSeconds));
                log.warn("Rate limit exceeded | key={} | waitSec={}", key, waitSeconds);
            }

            return new Response(probe.isConsumed(), headers);
        });
    }
}
