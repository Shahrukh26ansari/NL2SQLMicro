package com.queriai.gateway.filter;

import com.queriai.gateway.config.GatewayProperties;
import com.queriai.gateway.config.JwtUtil;
import com.queriai.gateway.exception.GatewayErrorResponse;
import com.queriai.gateway.security.TokenBlacklist;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Optional;

/**
 * JWT Authentication Gateway Filter Factory.
 *
 * Applied via  "- JwtAuth"  in application.yml route filters.
 *
 * What it does:
 *   1. Strips any existing X-User-Id / X-User-Roles headers (prevent spoofing)
 *   2. Checks if path is in the public-paths whitelist → skips if yes
 *   3. Extracts Bearer token from Authorization header
 *   4. Validates token via JwtUtil
 *   5. On success: forwards mutated request with X-User-Id, X-User-Roles,
 *                 X-Request-Id headers to downstream
 *   6. On failure: returns 401 JSON immediately, never reaches downstream
 *
 * Downstream trust contract:
 *   Services MUST trust X-User-Id / X-User-Roles only if they arrive
 *   from the gateway network (enforce via NetworkPolicy in K8s).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthGatewayFilterFactory
        extends AbstractGatewayFilterFactory<JwtAuthGatewayFilterFactory.Config> {

    private final JwtUtil              jwtUtil;
    private final GatewayProperties    props;
    private final ObjectMapper         mapper;
    private final TokenBlacklist       tokenBlacklist;

    public JwtAuthGatewayFilterFactory() {
        super(Config.class);
        this.jwtUtil         = null;
        this.props           = null;
        this.mapper          = new ObjectMapper();
        this.tokenBlacklist  = null;
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpRequest request = exchange.getRequest();
            String path = request.getURI().getPath();

            // ── 1. Strip spoofable downstream-trust headers ──────────
            ServerHttpRequest stripped = request.mutate()
                    .headers(h -> {
                        h.remove("X-User-Id");
                        h.remove("X-User-Roles");
                        h.remove("X-Authenticated");
                    })
                    .build();

            // ── 2. Public path bypass ─────────────────────────────────
            boolean isPublic = props.getJwt().getPublicPaths().stream()
                    .anyMatch(p -> matchesPattern(path, p));
            if (isPublic) {
                return chain.filter(exchange.mutate().request(stripped).build());
            }

            // ── 3. Extract Bearer token ───────────────────────────────
            String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            Optional<String> tokenOpt = jwtUtil.extractBearer(authHeader);

            if (tokenOpt.isEmpty()) {
                log.debug("Missing or malformed Authorization header | path={}", path);
                return unauthorized(exchange, "Missing or invalid Authorization header");
            }

            // ── 4. Validate token ─────────────────────────────────────
            Optional<Claims> claimsOpt = jwtUtil.validateAndExtract(tokenOpt.get());

            if (claimsOpt.isEmpty()) {
                log.debug("JWT validation failed | path={}", path);
                return unauthorized(exchange, "Token is expired or invalid");
            }

            // ── 4b. Blacklist check (revoked tokens) ──────────────────
            if (tokenBlacklist != null && tokenBlacklist.isRevoked(tokenOpt.get())) {
                log.warn("Revoked token used | path={}", path);
                return unauthorized(exchange, "Token has been revoked");
            }

            // ── 5. Mutate request — add trusted headers downstream ────
            Claims claims = claimsOpt.get();
            String userId  = claims.getSubject();
            String roles   = Optional.ofNullable(claims.get("roles", String.class))
                                     .orElse("USER");

            ServerHttpRequest authenticated = stripped.mutate()
                    .header("X-User-Id",      userId)
                    .header("X-User-Roles",   roles)
                    .header("X-Authenticated","true")
                    .build();

            log.debug("JWT valid | userId={} | roles={} | path={}", userId, roles, path);
            return chain.filter(exchange.mutate().request(authenticated).build());
        };
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private boolean matchesPattern(String path, String pattern) {
        // Support simple wildcard suffix: /fallback/**
        if (pattern.endsWith("/**")) {
            String prefix = pattern.substring(0, pattern.length() - 3);
            return path.startsWith(prefix);
        }
        return path.equals(pattern);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        GatewayErrorResponse body = GatewayErrorResponse.builder()
                .timestamp(Instant.now().toString())
                .status(HttpStatus.UNAUTHORIZED.value())
                .errorCode("UNAUTHORIZED")
                .message(message)
                .path(exchange.getRequest().getURI().getPath())
                .build();

        try {
            byte[] bytes = mapper.writeValueAsBytes(body);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException e) {
            return response.setComplete();
        }
    }

    /** Config placeholder — no per-route config needed for this filter */
    public static class Config {}
}
