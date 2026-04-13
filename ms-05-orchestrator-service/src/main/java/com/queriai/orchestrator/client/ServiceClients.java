package com.queriai.orchestrator.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * HTTP client wrappers for all downstream microservices.
 *
 * One component per service, each holding a typed WebClient.
 * All calls are blocking (block()) — the Orchestrator pipeline is
 * sequential and doesn't benefit from reactive chains here.
 *
 * Error handling:
 *   4xx → rethrow as ServiceCallException (caller handles)
 *   5xx → rethrow as ServiceCallException
 *   Timeout → rethrow as ServiceCallException
 *
 * The Orchestrator's pipeline service decides which failures are
 * fatal (Gatekeeper, AI, MCP) vs non-fatal (Cache, Session).
 */
public class ServiceClients {

    // ── Gatekeeper Client ─────────────────────────────────────────────────────

    @Slf4j
    @Component
    public static class GatekeeperClient {
        private final WebClient client;
        public GatekeeperClient(@Qualifier("gatekeeperWebClient") WebClient client) {
            this.client = client;
        }

        public Map<String, Object> validate(Map<String, Object> request) {
            log.debug("Calling Gatekeeper validate");
            return post("/api/gatekeeper/validate", request);
        }

        @SuppressWarnings("unchecked")
        private Map<String, Object> post(String path, Object body) {
            try {
                return client.post().uri(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(body)
                        .retrieve()
                        .bodyToMono(Map.class)
                        .map(m -> (Map<String, Object>) m)
                        .block();
            } catch (WebClientResponseException ex) {
                throw new ServiceCallException("GATEKEEPER",
                        ex.getStatusCode().value(), ex.getResponseBodyAsString());
            } catch (Exception ex) {
                throw new ServiceCallException("GATEKEEPER", 503, ex.getMessage());
            }
        }
    }

    // ── AI Agent Client ───────────────────────────────────────────────────────

    @Slf4j
    @Component
    public static class AiAgentClient {
        private final WebClient client;
        public AiAgentClient(@Qualifier("aiAgentWebClient") WebClient client) {
            this.client = client;
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> generate(Map<String, Object> request) {
            log.debug("Calling AI Agent generate");
            try {
                return client.post().uri("/api/ai/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .bodyToMono(Map.class)
                        .map(m -> (Map<String, Object>) m)
                        .block();
            } catch (WebClientResponseException ex) {
                throw new ServiceCallException("AI_AGENT",
                        ex.getStatusCode().value(), ex.getResponseBodyAsString());
            } catch (Exception ex) {
                throw new ServiceCallException("AI_AGENT", 503, ex.getMessage());
            }
        }
    }

    // ── MCP Connector Client ──────────────────────────────────────────────────

    @Slf4j
    @Component
    public static class McpConnectorClient {
        private final WebClient client;
        public McpConnectorClient(@Qualifier("mcpWebClient") WebClient client) {
            this.client = client;
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> execute(Map<String, Object> request) {
            log.debug("Calling MCP Connector execute");
            try {
                return client.post().uri("/api/mcp/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .bodyToMono(Map.class)
                        .map(m -> (Map<String, Object>) m)
                        .block();
            } catch (WebClientResponseException ex) {
                throw new ServiceCallException("MCP_CONNECTOR",
                        ex.getStatusCode().value(), ex.getResponseBodyAsString());
            } catch (Exception ex) {
                throw new ServiceCallException("MCP_CONNECTOR", 503, ex.getMessage());
            }
        }
    }

    // ── Cache Client ──────────────────────────────────────────────────────────

    @Slf4j
    @Component
    public static class CacheServiceClient {
        private final WebClient client;
        public CacheServiceClient(@Qualifier("cacheWebClient") WebClient client) {
            this.client = client;
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> lookup(Map<String, Object> request) {
            try {
                return client.post().uri("/api/cache/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .bodyToMono(Map.class)
                        .map(m -> (Map<String, Object>) m)
                        .block();
            } catch (Exception ex) {
                log.warn("Cache lookup failed (non-fatal): {}", ex.getMessage());
                return Map.of("hit", false);   // graceful degradation
            }
        }

        public void put(String mapName, Map<String, Object> request) {
            try {
                client.post().uri("/api/cache/" + mapName)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .toBodilessEntity()
                        .block();
            } catch (Exception ex) {
                log.warn("Cache put failed (non-fatal): {}", ex.getMessage());
            }
        }
    }

    // ── Session Client ────────────────────────────────────────────────────────

    @Slf4j
    @Component
    public static class SessionServiceClient {
        private final WebClient client;
        public SessionServiceClient(@Qualifier("sessionWebClient") WebClient client) {
            this.client = client;
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> getContext(String userId) {
            try {
                return client.get().uri("/api/sessions/me/context")
                        .header("X-User-Id", userId)
                        .retrieve()
                        .bodyToMono(Map.class)
                        .map(m -> (Map<String, Object>) m)
                        .block();
            } catch (Exception ex) {
                log.warn("Session getContext failed (non-fatal): {}", ex.getMessage());
                return Map.of("exists", false);
            }
        }

        public void touch(String userId) {
            try {
                client.post().uri("/api/sessions/me/touch")
                        .header("X-User-Id", userId)
                        .retrieve()
                        .toBodilessEntity()
                        .block();
            } catch (Exception ex) {
                log.warn("Session touch failed (non-fatal): {}", ex.getMessage());
            }
        }

        public void appendHistory(String userId, Map<String, Object> request) {
            try {
                client.post().uri("/api/sessions/me/history")
                        .header("X-User-Id", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .toBodilessEntity()
                        .block();
            } catch (Exception ex) {
                log.warn("Session appendHistory failed (non-fatal): {}", ex.getMessage());
            }
        }
    }

    // ── Exception ─────────────────────────────────────────────────────────────

    public static class ServiceCallException extends RuntimeException {
        private final String serviceName;
        private final int    statusCode;

        public ServiceCallException(String serviceName, int statusCode, String message) {
            super("[" + serviceName + "] HTTP " + statusCode + ": " + message);
            this.serviceName = serviceName;
            this.statusCode  = statusCode;
        }

        public String getServiceName() { return serviceName; }
        public int    getStatusCode()  { return statusCode;  }
    }
}
