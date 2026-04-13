package com.queriai.monitoring.service;

import com.queriai.monitoring.config.MonitoringProperties;
import com.queriai.monitoring.model.AiHourlyAggregate;
import com.queriai.monitoring.repository.AiHourlyAggregateRepository;
import com.queriai.monitoring.repository.AiRequestMetricRepository;
import com.queriai.monitoring.repository.DbExecutionMetricRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Core analytics service for the AI Monitoring Service.
 *
 * All query methods use "lastHours" (integer) so callers can request
 * any granularity:
 *   24  hours → last day (real-time ops dashboard)
 *   168 hours → last 7 days (weekly review)
 *   720 hours → last 30 days (monthly cost report)
 *
 * Scheduled jobs:
 *   hourlyAggregation() → every hour at :05, pre-computes ai_hourly_aggregate rows
 *   purgeOldRecords()   → nightly at 03:00 UTC, enforces retention policy
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MonitoringService {

    private final AiRequestMetricRepository   aiMetricRepo;
    private final AiHourlyAggregateRepository hourlyRepo;
    private final DbExecutionMetricRepository dbMetricRepo;
    private final CostCalculator              costCalc;
    private final MonitoringProperties        props;

    // ── Token usage ───────────────────────────────────────────────────────────

    public List<Map<String, Object>> getTokenUsage(int lastHours) {
        Instant since = hoursAgo(lastHours);
        return aiMetricRepo.usageByProvider(since);
    }

    public List<Map<String, Object>> getHourlyUsage(int lastHours) {
        Instant since = hoursAgo(lastHours);
        return aiMetricRepo.hourlyUsage(since);
    }

    // ── Cost ──────────────────────────────────────────────────────────────────

    public Map<String, Object> getCostSummary(int lastHours) {
        Instant since    = hoursAgo(lastHours);
        BigDecimal total = aiMetricRepo.totalCostSince(since);
        List<Map<String, Object>> byProvider = aiMetricRepo.usageByProvider(since);

        return Map.of(
                "totalCostUsd",      total != null ? total : BigDecimal.ZERO,
                "since",             since.toString(),
                "lastHours",         lastHours,
                "byProvider",        byProvider,
                "pricesPer1kTokens", props.getCostPer1kTokens()
        );
    }

    // ── Performance ───────────────────────────────────────────────────────────

    public Map<String, Object> getPerformance(int lastHours) {
        Instant since = hoursAgo(lastHours);
        return Map.of(
                "aiLatencyByProvider", aiMetricRepo.latencyByProvider(since),
                "dbPerformanceByType", dbMetricRepo.performanceByDbType(since),
                "since",               since.toString(),
                "lastHours",           lastHours
        );
    }

    // ── Error rates ───────────────────────────────────────────────────────────

    public Map<String, Object> getErrorRates(int lastHours) {
        Instant since = hoursAgo(lastHours);
        return Map.of(
                "aiErrorsByProvider", aiMetricRepo.errorRateByProvider(since),
                "dbSuccessRates",     dbMetricRepo.performanceByDbType(since),
                "since",              since.toString(),
                "lastHours",          lastHours
        );
    }

    // ── Dashboard summary ─────────────────────────────────────────────────────

    public Map<String, Object> getDashboardSummary(int lastHours) {
        Instant since     = hoursAgo(lastHours);
        BigDecimal total  = aiMetricRepo.totalCostSince(since);

        // Try hourly aggregates first (fast), fall back to raw metrics
        List<Map<String, Object>> rollup = hourlyRepo.rollupByProvider(since);
        boolean fromAggregate = !rollup.isEmpty();

        return Map.of(
                "tokenUsage",    aiMetricRepo.usageByProvider(since),
                "errorRates",    aiMetricRepo.errorRateByProvider(since),
                "aiLatency",     aiMetricRepo.latencyByProvider(since),
                "dbPerformance", dbMetricRepo.performanceByDbType(since),
                "totalCostUsd",  total != null ? total : BigDecimal.ZERO,
                "aggregateSummary", rollup,
                "dataSource",    fromAggregate ? "hourly_aggregate" : "raw_metrics",
                "since",         since.toString(),
                "lastHours",     lastHours
        );
    }

    // ── Hourly aggregate pre-computation ──────────────────────────────────────

    /**
     * Runs every hour at minute 5 (e.g. 14:05, 15:05).
     * Computes aggregate statistics for the previous complete hour and
     * upserts into ai_hourly_aggregate.
     * Dashboard queries use this table for fast time-series display.
     */
    @Scheduled(cron = "0 5 * * * *")
    @Transactional
    public void hourlyAggregation() {
        Instant prevHour = Instant.now().truncatedTo(ChronoUnit.HOURS)
                                        .minus(1, ChronoUnit.HOURS);
        Instant nextHour = prevHour.plus(1, ChronoUnit.HOURS);

        log.info("Hourly aggregation | bucket={}", prevHour);

        List<Map<String, Object>> rows = aiMetricRepo.usageByProvider(prevHour);

        for (Map<String, Object> row : rows) {
            String  provider     = safeStr(row.get("provider"));
            long    totalReq     = safeLong(row.get("totalRequests"));
            BigDecimal totalCost = safeDecimal(row.get("totalCostUsd"));
            BigDecimal avgLat    = safeDecimal(row.get("avgLatencyMs"));
            long    inputTokens  = safeLong(row.get("totalInputTokens"));
            long    outputTokens = safeLong(row.get("totalOutputTokens"));

            // Find or create the aggregate row for (hour, provider, "ALL")
            AiHourlyAggregate agg = hourlyRepo
                    .findByHourBucketAndAiProviderAndDbType(prevHour, provider, "ALL")
                    .orElseGet(() -> AiHourlyAggregate.builder()
                            .hourBucket(prevHour)
                            .aiProvider(provider)
                            .dbType("ALL")
                            .build());

            agg.setTotalRequests((int) totalReq);
            agg.setTotalInputTokens(inputTokens);
            agg.setTotalOutputTokens(outputTokens);
            agg.setTotalCostUsd(totalCost);
            agg.setAvgLatencyMs(avgLat);

            hourlyRepo.save(agg);
        }

        log.info("Hourly aggregation complete | bucket={} | providers={}",
                prevHour, rows.size());
    }

    // ── Scheduled purge ───────────────────────────────────────────────────────

    @Scheduled(cron = "0 0 3 * * *")    // 03:00 UTC daily
    @Transactional
    public void purgeOldRecords() {
        Instant rawCutoff = Instant.now().minus(props.getRetentionDays(), ChronoUnit.DAYS);
        // Keep hourly aggregates 2× longer — they're small and useful for trend analysis
        Instant aggCutoff = Instant.now().minus(props.getRetentionDays() * 2L, ChronoUnit.DAYS);

        log.info("Monitoring purge | rawCutoff={} | aggCutoff={}", rawCutoff, aggCutoff);

        int ai  = aiMetricRepo.deleteOlderThan(rawCutoff);
        int db  = dbMetricRepo.deleteOlderThan(rawCutoff);
        int agg = hourlyRepo.deleteOlderThan(aggCutoff);

        log.info("Monitoring purge complete | aiMetrics={} dbMetrics={} aggregates={}", ai, db, agg);
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private Instant hoursAgo(int hours) {
        return Instant.now().minus(hours, ChronoUnit.HOURS);
    }

    private String     safeStr(Object o)     { return o != null ? o.toString() : "UNKNOWN"; }
    private long       safeLong(Object o)    { return o instanceof Number n ? n.longValue() : 0L; }
    private BigDecimal safeDecimal(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal bd) return bd;
        try { return new BigDecimal(o.toString()).setScale(6, RoundingMode.HALF_UP); }
        catch (Exception e) { return BigDecimal.ZERO; }
    }
}
