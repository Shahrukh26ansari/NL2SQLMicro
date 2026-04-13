package com.queriai.config.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.config.server.environment.EnvironmentRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Admin/diagnostic endpoints for the Config Server.
 *
 * GET /api/config/status
 *   Returns Config Server status, backend type, and Git branch info.
 *   Used by Grafana dashboards and ops dashboards.
 *
 * GET /api/config/clients
 *   Returns the list of known microservice application names
 *   this server manages configuration for.
 *   Useful for verifying all services are registered correctly.
 *
 * These endpoints require CONFIG_CLIENT or ADMIN role (enforced by SecurityConfig).
 */
@Slf4j
@RestController
@RequestMapping("/api/config")
public class ConfigHealthController {

    @Value("${spring.cloud.config.server.git.uri:native-filesystem}")
    private String configBackendUri;

    @Value("${spring.cloud.config.server.git.default-label:main}")
    private String configBranch;

    @Value("${spring.application.name}")
    private String applicationName;

    private final EnvironmentRepository environmentRepository;

    public ConfigHealthController(EnvironmentRepository environmentRepository) {
        this.environmentRepository = environmentRepository;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of(
                "service",       applicationName,
                "status",        "UP",
                "backendUri",    maskCredentials(configBackendUri),
                "activeBranch",  configBranch,
                "timestamp",     Instant.now().toString()
        ));
    }

    @GetMapping("/clients")
    public ResponseEntity<Map<String, Object>> knownClients() {
        // List of services whose configs are managed by this server
        var clients = java.util.List.of(
                "api-gateway",
                "orchestrator-service",
                "mcp-connector-service",
                "cache-service",
                "session-service",
                "ai-agent-service",
                "gatekeeper-service",
                "audit-service",
                "ai-monitoring-service"
        );
        return ResponseEntity.ok(Map.of(
                "managedServices", clients,
                "count",           clients.size(),
                "sharedConfigKey", "shared"
        ));
    }

    private String maskCredentials(String uri) {
        // Mask password in URIs like https://user:pass@github.com/...
        return uri.replaceAll("://[^:]+:[^@]+@", "://***:***@");
    }
}
