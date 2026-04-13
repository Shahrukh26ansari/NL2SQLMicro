package com.queriai.monitoring.service;

import com.queriai.monitoring.config.MonitoringProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Calculates estimated USD cost for an AI request.
 *
 * @RefreshScope: When Config Server prices are updated and
 * /actuator/busrefresh is called, this bean is re-created with
 * the new price map. All subsequent cost calculations use the
 * updated prices — no pod restart needed.
 *
 * Formula:
 *   cost = (inputTokens + outputTokens) / 1000 × pricePerThousand
 *
 * Note: This is an estimation. Actual billing varies by:
 *   - Prompt caching discounts
 *   - Batch API pricing
 *   - Enterprise agreements
 */
@Slf4j
@Component
@RefreshScope
@RequiredArgsConstructor
public class CostCalculator {

    private final MonitoringProperties props;
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    /**
     * Estimates the cost in USD for the given token counts and provider.
     *
     * @param inputTokens  number of input/prompt tokens
     * @param outputTokens number of output/completion tokens
     * @param provider     AI provider key (OPENAI, CLAUDE, GEMINI, OLLAMA, AUTO)
     * @return             estimated cost in USD, rounded to 6 decimal places
     */
    public BigDecimal estimate(int inputTokens, int outputTokens, String provider) {
        BigDecimal pricePerThousand = props.getCostPer1kTokens()
                .getOrDefault(
                        provider != null ? provider.toUpperCase() : "AUTO",
                        props.getCostPer1kTokens().getOrDefault("AUTO", BigDecimal.ZERO)
                );

        if (pricePerThousand.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;   // Ollama / free providers
        }

        int totalTokens = inputTokens + outputTokens;
        BigDecimal cost = BigDecimal.valueOf(totalTokens)
                .divide(THOUSAND, 10, RoundingMode.HALF_UP)
                .multiply(pricePerThousand)
                .setScale(6, RoundingMode.HALF_UP);

        log.debug("Cost estimate | provider={} | tokens={} | cost=${}", provider, totalTokens, cost);
        return cost;
    }

    /** Returns the configured price per 1K tokens for a provider */
    public BigDecimal priceFor(String provider) {
        return props.getCostPer1kTokens().getOrDefault(
                provider != null ? provider.toUpperCase() : "AUTO",
                BigDecimal.ZERO);
    }
}
