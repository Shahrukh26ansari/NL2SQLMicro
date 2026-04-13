package com.queriai.auth.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app")
public class AuthProperties {

    private Jwt   jwt   = new Jwt();
    private Seed  seed  = new Seed();
    private Kafka kafka = new Kafka();

    @Data
    public static class Jwt {
        private String secret          = "5367566B59703373367639792F423F4528482B4D6251655468576D5A71347437";
        private long   accessExpiryMs  = 86_400_000L;    // 24 hours
        private long   refreshExpiryMs = 604_800_000L;   // 7 days
    }

    @Data
    public static class Seed {
        private String adminUsername   = "admin";
        private String adminPassword   = "Admin@123!";
        private String analystUsername = "analyst";
        private String analystPassword = "Analyst@123!";
    }

    @Data
    public static class Kafka {
        private String topicAuthEvents = "auth-events";
        private String topicAuditLogs  = "audit-logs";
    }
}
