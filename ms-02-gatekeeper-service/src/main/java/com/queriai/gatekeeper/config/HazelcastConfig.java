package com.queriai.gatekeeper.config;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Hazelcast configuration for the Gatekeeper Service.
 *
 * Used exclusively for Bucket4j distributed rate-limit buckets.
 * One IMap entry per userId (or IP if no userId).
 *
 * Map: "gatekeeper-rate-buckets"
 *   TTL:     5 min idle (clean up inactive users)
 *   MaxSize: 100,000 entries per node (handles 100K concurrent users)
 *   Backup:  1 (rate state survives single pod failure)
 */
@Configuration
@RequiredArgsConstructor
public class HazelcastConfig {

    private static final String BUCKET_MAP = "gatekeeper-rate-buckets";

    @Bean
    public HazelcastInstance hazelcastInstance() {
        Config cfg = new Config();
        cfg.setInstanceName("gatekeeper-hz");

        // Network
        NetworkConfig network = cfg.getNetworkConfig();
        network.setPort(5705);
        network.getJoin().getMulticastConfig().setEnabled(false);
        String members = System.getenv().getOrDefault("HAZELCAST_MEMBERS", "127.0.0.1");
        TcpIpConfig tcpIp = network.getJoin().getTcpIpConfig().setEnabled(true);
        for (String m : members.split(",")) tcpIp.addMember(m.trim());

        // Rate-limit bucket map
        MapConfig bucketMap = new MapConfig(BUCKET_MAP);

        bucketMap.setTimeToLiveSeconds(300); // 5 min TTL

        bucketMap.setEvictionConfig(
                new EvictionConfig()
                        .setSize(100_000)                      // ✅ max entries
                        .setMaxSizePolicy(MaxSizePolicy.PER_NODE) // ✅ required
                        .setEvictionPolicy(EvictionPolicy.LRU) // ✅ eviction
        );

        bucketMap.setBackupCount(1);

        cfg.addMapConfig(bucketMap);

        return Hazelcast.newHazelcastInstance(cfg);
    }
}
