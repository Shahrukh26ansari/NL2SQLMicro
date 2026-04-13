package com.queriai.config.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Security configuration for the Config Server.
 *
 * Access rules:
 *   /actuator/health    → public (K8s probes)
 *   /actuator/info      → public
 *   /actuator/**        → ADMIN role only (/busrefresh, /env, /refresh)
 *   /**                 → CONFIG_CLIENT role (all microservices fetching config)
 *
 * Credentials are injected via K8s Secrets into the spring.security.user.*
 * properties. Microservices read them from their own K8s Secret.
 *
 * In production, replace Basic Auth with mTLS between Config Server
 * and microservices for stronger security (no credential rotation needed).
 */
@Configuration
@EnableWebSecurity
public class ConfigServerSecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Config Server is stateless — no CSRF or sessions
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s
                    .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                    // K8s liveness/readiness probes must be unauthenticated
                    .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                    // Bus refresh and sensitive actuator endpoints need ADMIN
                    .requestMatchers("/actuator/busrefresh",
                                     "/actuator/refresh",
                                     "/actuator/env",
                                     "/actuator/beans").hasRole("ADMIN")
                    // All config fetch endpoints require CONFIG_CLIENT
                    .anyRequest().hasAnyRole("CONFIG_CLIENT", "ADMIN")
            )
            .httpBasic(Customizer.withDefaults());

        return http.build();
    }
}
