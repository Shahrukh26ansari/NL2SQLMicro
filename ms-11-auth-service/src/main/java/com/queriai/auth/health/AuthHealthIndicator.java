package com.queriai.auth.health;

import com.queriai.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component("authDatabase")
@RequiredArgsConstructor
public class AuthHealthIndicator implements HealthIndicator {

    private final UserRepository userRepo;

    @Override
    public Health health() {
        try {
            long userCount = userRepo.count();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("totalUsers",    userCount);
            details.put("dbConnectivity","OK");
            return Health.up().withDetails(details).build();
        } catch (Exception ex) {
            return Health.down()
                    .withDetail("dbConnectivity", "FAILED")
                    .withDetail("error", ex.getMessage()).build();
        }
    }
}
