package com.queriai.gateway.config;


import com.hazelcast.config.Config;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.grid.hazelcast.HazelcastProxyManager;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Rate limiting: Bucket4j token-bucket algorithm backed by Hazelcast IMap.
 *
 * All Gateway replicas share the same distributed bucket state per IP,
 * ensuring global (not per-pod) enforcement of the rate limit.
 *
 * Limit: 60 requests / minute per client IP (configurable via app.rate-limit.*).
 * Exceeded requests receive HTTP 429 with Retry-After header.
 */
@Configuration
@RequiredArgsConstructor
public class RateLimitConfig {

    private static final String BUCKET_MAP = "rate-limit-buckets";

    private final HazelcastInstance hazelcast;
    private final GatewayProperties props;

    @Bean
    @SuppressWarnings("unchecked")
    public ProxyManager<String> bucketProxyManager() {
        IMap<String, byte[]> map = hazelcast.getMap(BUCKET_MAP);
        return new HazelcastProxyManager<>(map);
    }

    /**
     * Spring Cloud Gateway RateLimiter bean.
     * Wired in application.yml: rate-limiter: "#{@ipRateLimiter}"
     */
    @Bean
    public RateLimiter<String> ipRateLimiter(ProxyManager<String> proxyManager) {
        return new Bucket4jGatewayRateLimiter(proxyManager, props.getRateLimit());
    }

    /**
     * KeyResolver: extracts client IP (X-Forwarded-For aware).
     * Wired in application.yml: key-resolver: "#{@ipKeyResolver}"
     */
    @Bean
    @Primary
    public KeyResolver ipKeyResolver() {
        return exchange -> {
            String ip = Optional
                .ofNullable(exchange.getRequest().getHeaders().getFirst("X-Forwarded-For"))
                .map(h -> h.split(",")[0].trim())
                .orElse(Optional.ofNullable(exchange.getRequest().getRemoteAddress())
                    .map(addr -> addr.getAddress().getHostAddress())
                    .orElse("unknown"));
            return Mono.just(ip);
        };
    }

    /**
     * KeyResolver: extracts authenticated userId from X-User-Id header (set by JwtAuthGatewayFilterFactory).
     * Wired in application.yml: key-resolver: "#{@userKeyResolver}"
     * Falls back to IP if header is absent (unauthenticated requests).
     */
    @Bean
    public KeyResolver userKeyResolver() {
        return exchange -> {
            String userId = Optional
                .ofNullable(exchange.getRequest().getHeaders().getFirst("X-User-Id"))
                .orElseGet(() -> Optional
                    .ofNullable(exchange.getRequest().getRemoteAddress())
                    .map(addr -> "ip:" + addr.getAddress().getHostAddress())
                    .orElse("anonymous"));
            return Mono.just(userId);
        };
    }

    // ── Inner adapter: bridges Bucket4j → Spring Cloud Gateway RateLimiter ──

    @RequiredArgsConstructor
    public static class Bucket4jGatewayRateLimiter implements RateLimiter<String> {

        private final ProxyManager<String> proxyManager;
        private final GatewayProperties.RateLimit cfg;

        @Override
        public Mono<Response> isAllowed(String routeId, String key) {
            BucketConfiguration bucketConfig = BucketConfiguration.builder()
                .addLimit(Bandwidth.builder()
                    .capacity(cfg.getCapacity())
                    .refillGreedy(cfg.getRefillTokens(),
                        Duration.ofMinutes(cfg.getRefillPeriodMinutes()))
                    .build())
                .build();

            var bucket = proxyManager.builder().build(key, () -> bucketConfig);
            var probe  = bucket.tryConsumeAndReturnRemaining(1);

            if (probe.isConsumed()) {
                return Mono.just(new Response(true, Map.of(
                    "X-RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()),
                    "X-RateLimit-Limit",     String.valueOf(cfg.getCapacity())
                )));
            }
            long retryAfter = probe.getNanosToWaitForRefill() / 1_000_000_000L;
            return Mono.just(new Response(false, Map.of(
                "X-RateLimit-Remaining", "0",
                "X-RateLimit-Limit",     String.valueOf(cfg.getCapacity()),
                "Retry-After",           String.valueOf(retryAfter)
            )));
        }


        public Map<String, String> getHeaders(Config config, String remaining) {
            return Map.of();
        }

        @Override
        public Class<String> getConfigClass() { return String.class; }

        @Override
        public String newConfig() { return ""; }

        @Override
        public Map<String, String> getConfig() {
            return Map.of();
        }
    }
}
