package com.queriai.monitoring.health;

import com.queriai.monitoring.repository.AiRequestMetricRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom Actuator HealthIndicator for the AI Monitoring Service.
 *
 * Exposed at: GET /actuator/health
 *
 * Reports:
 *   - Total metrics rows stored (database reachability check)
 *   - Number of AI providers seen in the last hour (consumer liveness)
 *   - Database connectivity status
 *
 * Status DOWN if:
 *   - Database is unreachable (count() throws)
 *   - Zero providers seen in the last hour when the platform is expected
 *     to have traffic (logged as warning, not used for DOWN status — avoids
 *     false alerts in dev/idle environments)
 */
@Component("aiMonitoringDb")
@RequiredArgsConstructor
public class MonitoringHealthIndicator implements HealthIndicator {

    private final AiRequestMetricRepository aiMetricRepo;

    @Override
    public Health health() {
        try {
            long    totalStored   = aiMetricRepo.count();
            Instant lastHour      = Instant.now().minus(1, ChronoUnit.HOURS);
            List<Map<String, Object>> recentUsage = aiMetricRepo.usageByProvider(lastHour);

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("totalMetricsStored",  totalStored);
            details.put("providersSeenLastHour", recentUsage.size());
            details.put("dbConnectivity",       "OK");

            if (recentUsage.isEmpty()) {
                details.put("note", "No AI requests in the last hour — platform may be idle");
            }

            return Health.up().withDetails(details).build();

        } catch (Exception ex) {
            return Health.down()
                    .withDetail("dbConnectivity", "FAILED")
                    .withDetail("error", ex.getMessage())
                    .build();
        }
    }
}
