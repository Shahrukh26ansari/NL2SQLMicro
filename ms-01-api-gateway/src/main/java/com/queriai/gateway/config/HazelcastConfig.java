package com.queriai.gateway.config;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Hazelcast configuration for the API Gateway.
 *
 * Used exclusively for distributed rate-limiting buckets (Bucket4j).
 * This keeps rate-limit state consistent across multiple Gateway pod replicas.
 *
 * Map: "rate-limit-buckets"
 *   TTL:         5 minutes (clean up idle IPs)
 *   Max size:    50 000 entries (anti-DDoS guard)
 *   Eviction:    LRU
 *   Backup:      1 replica (survives single pod failure)
 */
@Configuration
public class HazelcastConfig {

    private static final String RATE_LIMIT_MAP = "rate-limit-buckets";

    @Bean
    public HazelcastInstance hazelcastInstance() {
        Config cfg = new Config();
        cfg.setInstanceName("api-gateway-hz");

        // Network: use default multicast in dev; switch to TCP/IP in K8s
        NetworkConfig network = cfg.getNetworkConfig();
        network.getJoin().getMulticastConfig().setEnabled(false);
        network.getJoin().getTcpIpConfig()
               .setEnabled(true)
               .addMember("127.0.0.1");   // Override via JAVA_OPTS in K8s

        // Rate-limit buckets map
        MapConfig bucketMap = new MapConfig(RATE_LIMIT_MAP);
        bucketMap.setTimeToLiveSeconds(300); // 5 min TTL

        bucketMap.setEvictionConfig(
                new EvictionConfig()
                        .setSize(50_000)
                        .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                        .setEvictionPolicy(EvictionPolicy.LRU)
        );

        bucketMap.setBackupCount(1);

        cfg.addMapConfig(bucketMap);

        return Hazelcast.newHazelcastInstance(cfg);
    }
}
