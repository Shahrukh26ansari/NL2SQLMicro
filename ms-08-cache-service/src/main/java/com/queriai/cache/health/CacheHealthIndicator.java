package com.queriai.cache.health;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cluster.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Actuator health indicator for the Cache Service.
 *
 * Reports:
 *   - Hazelcast cluster member count and addresses
 *   - Per-map entry counts and owned partition count
 *   - Overall status: DOWN if cluster has fewer than 2 members
 *     (single-member cluster means data loss risk on pod failure)
 */
@Component("hazelcastCluster")
@RequiredArgsConstructor
public class CacheHealthIndicator implements HealthIndicator {

    private static final String[] MAP_NAMES = {
            "query-results", "ai-responses", "schema-metadata"
    };

    private final HazelcastInstance hz;

    @Override
    public Health health() {
        var cluster = hz.getCluster();
        int memberCount = cluster.getMembers().size();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("clusterName",  hz.getConfig().getInstanceName());
        details.put("memberCount",  memberCount);
        details.put("members",      cluster.getMembers().stream()
                .map(Member::getAddress)
                .map(Object::toString)
                .toList());

        for (String mapName : MAP_NAMES) {
            var map = hz.getMap(mapName);
            var stats = map.getLocalMapStats();
            details.put(mapName + ".size",        map.size());
            details.put(mapName + ".ownedEntries", stats.getOwnedEntryCount());
            details.put(mapName + ".hits",         stats.getHits());
        }

        // Healthy only with 2+ members (ensures backup partition availability)
        return memberCount >= 2
                ? Health.up().withDetails(details).build()
                : Health.down()
                        .withDetail("warning", "Single-member cluster — no HA")
                        .withDetails(details)
                        .build();
    }
}
