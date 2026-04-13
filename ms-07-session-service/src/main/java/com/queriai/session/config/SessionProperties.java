package com.queriai.session.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "session")
public class SessionProperties {

    private Hazelcast hazelcast = new Hazelcast();
    private int       ttlMinutes          = 30;
    private int       maxHistoryEntries   = 20;
    private Kafka     kafka               = new Kafka();
    private Jwt       jwt                 = new Jwt();

    @Data
    public static class Hazelcast {
        private String mapName = "queriai-sessions";
        private int    port    = 5704;
    }

    @Data
    public static class Kafka {
        private String topicSessionEvents = "session-events";
    }

    @Data
    public static class Jwt {
        private String secret;
    }
}
