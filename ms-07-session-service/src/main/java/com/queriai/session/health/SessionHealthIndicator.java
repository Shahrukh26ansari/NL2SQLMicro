package com.queriai.session.health;

import com.hazelcast.cluster.Member;
import com.hazelcast.core.HazelcastInstance;
import com.queriai.session.config.SessionProperties;
import com.queriai.session.service.SessionStoreService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Custom Actuator HealthIndicator for the Session Service.
 *
 * Reports:
 *   - Hazelcast cluster member count
 *   - Total active session count (cluster-wide)
 *   - Locally owned session count (this pod)
 *   - Session map TTL configuration
 *
 * Status DOWN if cluster has fewer than 2 members (no backup availability).
 */
@Component("sessionCluster")
@RequiredArgsConstructor
public class SessionHealthIndicator implements HealthIndicator {

    private final HazelcastInstance    hz;
    private final SessionStoreService  sessionService;
    private final SessionProperties    props;

    @Override
    public Health health() {
        int memberCount = hz.getCluster().getMembers().size();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("clusterMembers",     memberCount);
        details.put("memberAddresses",    hz.getCluster().getMembers().stream()
                .map(Member::getAddress).map(Object::toString).toList());
        details.put("activeSessions",     sessionService.activeSessionCount());
        details.put("localOwnedSessions", sessionService.localOwnedSessionCount());
        details.put("sessionTtlMinutes",  props.getTtlMinutes());
        details.put("maxHistoryEntries",  props.getMaxHistoryEntries());

        return memberCount >= 2
                ? Health.up().withDetails(details).build()
                : Health.down()
                        .withDetail("warning", "Single-member cluster — sessions have no backup")
                        .withDetails(details).build();
    }
}
