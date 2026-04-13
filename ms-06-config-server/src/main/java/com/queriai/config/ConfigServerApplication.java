package com.queriai.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

/**
 * QueryAI – Config Server  (Microservice #7)
 *
 * Spring Cloud Config Server — centralised external configuration
 * for all QueryAI microservices.
 *
 * ── How it works ────────────────────────────────────────────────────────
 *
 *  At startup, each microservice's bootstrap.yml points to this server:
 *
 *    spring:
 *      config:
 *        import: configserver:http://config-server:8888
 *      cloud:
 *        config:
 *          uri:      http://config-server:8888
 *          username: configuser
 *          password: configpass
 *
 *  This server then serves:
 *    GET /{application}/{profile}[/{label}]
 *
 *  Example:
 *    GET /orchestrator/prod/main
 *    → merges shared/application.yml + orchestrator/application.yml
 *    → returns the effective config for the orchestrator in prod
 *
 * ── Config layering (priority order, high → low) ────────────────────────
 *   1. {application}/{profile}.yml       (e.g. orchestrator/prod.yml)
 *   2. {application}/application.yml     (e.g. orchestrator/application.yml)
 *   3. shared/{profile}.yml              (e.g. shared/prod.yml)
 *   4. shared/application.yml            (baseline for all services)
 *
 * ── Live config refresh ──────────────────────────────────────────────────
 *   POST /actuator/busrefresh
 *   → publishes RefreshRemoteApplicationEvent on Kafka topic "config-refresh"
 *   → ALL microservices with @RefreshScope beans reload their config
 *   → No pod restarts needed for property changes
 *
 * ── Encryption ───────────────────────────────────────────────────────────
 *   POST /encrypt   body=plaintext  → returns {cipher}...
 *   POST /decrypt   body={cipher}…  → returns plaintext
 *   Values tagged {cipher} in config files are decrypted transparently.
 *   The encrypt.key never leaves the Config Server pod (stored in K8s Secret).
 *
 * ── Security ─────────────────────────────────────────────────────────────
 *   All endpoints protected by HTTP Basic Auth.
 *   Microservices use a service account credential (not user credentials).
 *   /actuator/busrefresh additionally requires ADMIN role.
 */
@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}
