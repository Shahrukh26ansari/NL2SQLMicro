package com.queriai.gatekeeper.health;

import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Custom health indicator for the Gatekeeper Service.
 *
 * Reports:
 *   - Hazelcast cluster members (rate-limit bucket distribution)
 *   - Active rate-limit bucket count (proxy for active user count)
 *
 * Status DOWN if Hazelcast is not reachable (single-member isolated).
 */
@Component("gatekeeperHazelcast")
@RequiredArgsConstructor
public class GatekeeperHealthIndicator implements HealthIndicator {

    private final HazelcastInstance hz;

    @Override
    public Health health() {
        try {
            int memberCount   = hz.getCluster().getMembers().size();
            long bucketCount  = hz.getMap("gatekeeper-rate-buckets").size();

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("clusterMembers",      memberCount);
            details.put("activeRateBuckets",   bucketCount);
            details.put("hazelcastInstance",   hz.getName());

            return memberCount >= 1
                    ? Health.up().withDetails(details).build()
                    : Health.down()
                            .withDetail("error", "Hazelcast has no members")
                            .withDetails(details).build();

        } catch (Exception ex) {
            return Health.down()
                    .withDetail("error", ex.getMessage()).build();
        }
    }
}
