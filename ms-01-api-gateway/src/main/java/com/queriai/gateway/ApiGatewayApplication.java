package com.queriai.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * QueryAI – API Gateway Microservice
 *
 * Single entry point for all external traffic. Responsibilities:
 *   1. JWT authentication (stateless)
 *   2. Per-IP rate limiting (Bucket4j + Hazelcast)
 *   3. Dynamic request routing to downstream services
 *   4. Circuit breaking (Resilience4j)
 *   5. Retry with exponential backoff
 *   6. Security headers injection
 *   7. Distributed tracing (Zipkin)
 *   8. Prometheus metrics
 *
 * Built on Spring Cloud Gateway (Project Reactor / WebFlux — fully non-blocking).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
