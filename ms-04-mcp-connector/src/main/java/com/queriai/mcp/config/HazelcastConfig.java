package com.queriai.mcp.config;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Hazelcast configuration for the MCP Connector Service.
 *
 * This Hazelcast instance is used exclusively for the connector pool map:
 *   Map: "mcp-connector-pool"
 *     - Tracks alive connector keys across all pod replicas
 *     - TTL-based eviction (from McpProperties.connectorPool.ttlMinutes)
 *     - Near-cache: each pod keeps a local copy of frequently-accessed keys
 *       (avoids network hop on repeated requests to the same DB)
 *     - Eviction: LRU, max 200 entries per node
 *     - Backup count: 1 (survives single pod failure)
 *
 * Note: ManagedConnector objects (actual DataSources) are NOT stored in
 * Hazelcast — they are not serializable. Only the Boolean "alive" markers
 * are stored. See ConnectorPoolService for the two-layer architecture.
 *
 * K8s deployment:
 *   Uses TCP/IP discovery with member list from HAZELCAST_MEMBERS env var.
 *   For production, switch to the Hazelcast Kubernetes Discovery Plugin
 *   (com.hazelcast:hazelcast-kubernetes) with K8s service discovery.
 */
@Configuration
@RequiredArgsConstructor
public class HazelcastConfig {

    private static final String POOL_MAP = "mcp-connector-pool";

    private final McpProperties props;

    @Bean
    public HazelcastInstance hazelcastInstance() {
        Config cfg = new Config();
        cfg.setInstanceName("mcp-connector-hz");

        // ── Network ───────────────────────────────────────────────────────
        NetworkConfig network = cfg.getNetworkConfig();
        network.setPort(5702);   // avoid clash with other services on 5701
        network.getJoin().getMulticastConfig().setEnabled(false);

        String members = System.getenv().getOrDefault(
                "HAZELCAST_MEMBERS", "127.0.0.1");
        TcpIpConfig tcpIp = network.getJoin().getTcpIpConfig();
        tcpIp.setEnabled(true);
        for (String m : members.split(",")) {
            tcpIp.addMember(m.trim());
        }

        // ── Connector pool map ────────────────────────────────────────────
        MapConfig poolMap = new MapConfig(POOL_MAP);
        poolMap.setTimeToLiveSeconds(
                (int) (props.getConnectorPool().getTtlMinutes() * 60));
        poolMap.setEvictionConfig(
                new EvictionConfig()
                        .setSize(50_000)
                        .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                        .setEvictionPolicy(EvictionPolicy.LRU)
        );

        poolMap.setBackupCount(1);

        // Near-cache for fast local lookups (cache the "alive" boolean per pod)
        if (props.getConnectorPool().isNearCacheEnabled()) {
            NearCacheConfig nearCache = new NearCacheConfig(POOL_MAP);
            nearCache.setTimeToLiveSeconds(
                    props.getConnectorPool().getNearCacheTtlSeconds());
            nearCache.setMaxIdleSeconds(
                    props.getConnectorPool().getNearCacheTtlSeconds());
            nearCache.getEvictionConfig()
                     .setEvictionPolicy(EvictionPolicy.LRU)
                     .setSize(props.getConnectorPool().getMaxSize());
            poolMap.setNearCacheConfig(nearCache);
        }

        cfg.addMapConfig(poolMap);

        return Hazelcast.newHazelcastInstance(cfg);
    }
}
