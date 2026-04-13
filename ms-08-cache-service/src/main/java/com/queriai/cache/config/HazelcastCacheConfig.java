package com.queriai.cache.config;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.spring.cache.HazelcastCacheManager;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Hazelcast IMDG configuration for the Cache Service.
 *
 * Three IMap configurations, each tuned for its use case:
 *
 *  ┌─────────────────┬────────────┬──────────┬───────────┬────────────┐
 *  │ Map             │ TTL        │ Max Size │ Near-TTL  │ Backup     │
 *  ├─────────────────┼────────────┼──────────┼───────────┼────────────┤
 *  │ query-results   │  5 min     │ 10 000   │  30s      │  1 sync    │
 *  │ ai-responses    │ 10 min     │  5 000   │  60s      │  1 sync    │
 *  │ schema-metadata │  1 hour    │    500   │ 300s      │  1 sync    │
 *  └─────────────────┴────────────┴──────────┴───────────┴────────────┘
 *
 * Near-Cache strategy:
 *   Each Cache Service pod keeps a local copy of recently accessed entries.
 *   Read-heavy keys (hot query patterns) are served entirely from local memory
 *   without any network hop. Near-cache entries expire independently of the
 *   main map TTL (always shorter — ensures eventual consistency within seconds).
 *
 * Partitioning:
 *   Hazelcast partitions data into 271 primary partitions by default.
 *   With 2 pods, each owns ~135 partitions + 135 backup partitions.
 *   With 4 pods, each owns ~68 + 68. Linear horizontal scale.
 *
 * Eviction policy: LRU on all maps.
 *   Under memory pressure the oldest unused entries are evicted first,
 *   preserving hot-path cache entries.
 */
@Configuration
@RequiredArgsConstructor
public class HazelcastCacheConfig {

    private final CacheProperties props;

    @Bean
    public HazelcastInstance hazelcastInstance() {
        Config cfg = new Config();
        cfg.setInstanceName("cache-service-hz");

        // ── Network ───────────────────────────────────────────────────────
        NetworkConfig network = cfg.getNetworkConfig();
        network.setPort(5703);
        network.getJoin().getMulticastConfig().setEnabled(false);

        String members = System.getenv().getOrDefault("HAZELCAST_MEMBERS", "127.0.0.1");
        TcpIpConfig tcpIp = network.getJoin().getTcpIpConfig().setEnabled(true);
        for (String m : members.split(",")) tcpIp.addMember(m.trim());

        // ── Map configurations ────────────────────────────────────────────
        cfg.addMapConfig(buildMapConfig(props.getQueryResults()));
        cfg.addMapConfig(buildMapConfig(props.getAiResponses()));
        cfg.addMapConfig(buildMapConfig(props.getSchemaMetadata()));

        // ── Management Center (optional — enable for Hazelcast MC UI) ────
        // cfg.getManagementCenterConfig()
        //    .setScriptingEnabled(false)
        //    .addTrustedInterface("10.0.0.0/8");

        return Hazelcast.newHazelcastInstance(cfg);
    }

    @Bean
    @Primary
    public CacheManager cacheManager(HazelcastInstance hz) {
        return new HazelcastCacheManager(hz);
    }

    // ── Private builders ──────────────────────────────────────────────────────

    private MapConfig buildMapConfig(CacheProperties.CacheConfig cc) {
        MapConfig map = new MapConfig(cc.getMapName());

        // TTL: entry expires this many seconds after creation
        map.setTimeToLiveSeconds(cc.getTtlSeconds());

        // Max idle: entry expires if not accessed for this long
        // Set to half the TTL to keep active entries alive
        map.setMaxIdleSeconds(cc.getTtlSeconds() / 2);

        // Max size per node (entries)
        map.setEvictionConfig(new EvictionConfig()
                .setSize(cc.getMaxSize())
                .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                .setEvictionPolicy(EvictionPolicy.LRU));

        // LRU eviction when max size is reached
        map.setEvictionConfig(new EvictionConfig()
                .setEvictionPolicy(EvictionPolicy.LRU)
                .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                .setSize(cc.getMaxSize()));

        // 1 sync backup: survives single node failure without data loss
        map.setBackupCount(1);
        map.setAsyncBackupCount(0);

        // Read-backup-data: allow reads from backup partitions (lower latency)
        map.setReadBackupData(true);

        // Near-cache: pod-local copy of hot entries
        NearCacheConfig nearCache = new NearCacheConfig(cc.getMapName());
        nearCache.setTimeToLiveSeconds(cc.getNearCacheTtl());
        nearCache.setMaxIdleSeconds(cc.getNearCacheTtl());
        nearCache.setInvalidateOnChange(true);   // invalidate on remote update
        nearCache.getEvictionConfig()
                 .setEvictionPolicy(EvictionPolicy.LRU)
                 .setSize(cc.getMaxSize() / 4);   // local near-cache = 25% of main
        map.setNearCacheConfig(nearCache);

        // Statistics for Prometheus metrics
        map.setStatisticsEnabled(true);

        return map;
    }
}
