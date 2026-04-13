package com.queriai.session.config;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.hazelcast.config.annotation.web.http.EnableHazelcastHttpSession;

/**
 * Hazelcast configuration for the Session Service.
 *
 * One IMap manages all user sessions:
 *   Map: "queriai-sessions"
 *     TTL:          30 min idle (configurable) — session expires after inactivity
 *     Max size:     50,000 entries per node    — supports ~50K concurrent users/node
 *     Eviction:     LRU — oldest inactive sessions evicted under memory pressure
 *     Backup count: 1  — survives single pod failure without session loss
 *     Near-cache:   60s — active users (repeated requests within 60s) served locally
 *
 * @EnableHazelcastHttpSession wires this HazelcastInstance into Spring Session,
 * enabling @SessionAttributes, HttpSession, and Spring Security session management
 * to use Hazelcast transparently.
 *
 * Near-cache strategy for sessions:
 *   A user making multiple requests in quick succession (common in the UI —
 *   opening the workspace, selecting a provider, then running a query) will
 *   hit the near-cache on all reads after the first. The near-cache is
 *   invalidated on write (setProvider, setDatabase, appendHistory), ensuring
 *   the next read gets the freshest data.
 */
@Configuration
@RequiredArgsConstructor
@EnableHazelcastHttpSession(
        sessionMapName    = "queriai-sessions",
        maxInactiveIntervalInSeconds = 1800   // 30 minutes
)
public class HazelcastSessionConfig {

    private final SessionProperties props;

    @Bean
    public HazelcastInstance hazelcastInstance() {
        Config cfg = new Config();
        cfg.setInstanceName("session-service-hz");

        // ── Network ───────────────────────────────────────────────────────
        NetworkConfig network = cfg.getNetworkConfig();
        network.setPort(props.getHazelcast().getPort());
        network.getJoin().getMulticastConfig().setEnabled(false);

        String members = System.getenv().getOrDefault("HAZELCAST_MEMBERS", "127.0.0.1");
        TcpIpConfig tcpIp = network.getJoin().getTcpIpConfig().setEnabled(true);
        for (String m : members.split(",")) tcpIp.addMember(m.trim());

        // ── Session map ───────────────────────────────────────────────────
        MapConfig sessionMap = new MapConfig(props.getHazelcast().getMapName());

        // TTL: session expires after this many seconds of inactivity
        sessionMap.setTimeToLiveSeconds(props.getTtlMinutes() * 60);
        sessionMap.setMaxIdleSeconds(props.getTtlMinutes() * 60);

        // 50K sessions per node; scale horizontally for more
        sessionMap.setEvictionConfig(
                new EvictionConfig()
                        .setSize(50_000)
                        .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                        .setEvictionPolicy(EvictionPolicy.LRU)
        );

        // 1 sync backup — session survives single pod failure
        sessionMap.setBackupCount(1);
        sessionMap.setAsyncBackupCount(0);
        sessionMap.setReadBackupData(true);

        // Near-cache for active users
        NearCacheConfig nearCache = new NearCacheConfig(props.getHazelcast().getMapName());
        nearCache.setTimeToLiveSeconds(60);
        nearCache.setMaxIdleSeconds(30);
        nearCache.setInvalidateOnChange(true);   // crucial — writes invalidate near-cache
        nearCache.getEvictionConfig()
                 .setEvictionPolicy(EvictionPolicy.LRU)
                 .setSize(10_000);   // near-cache holds 10K hot-session entries per pod
        sessionMap.setNearCacheConfig(nearCache);
        sessionMap.setStatisticsEnabled(true);

        cfg.addMapConfig(sessionMap);

        return Hazelcast.newHazelcastInstance(cfg);
    }
}
