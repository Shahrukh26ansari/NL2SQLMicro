-- ══════════════════════════════════════════════════════════════
--  AI Monitoring Database Schema — V1 baseline
-- ══════════════════════════════════════════════════════════════

-- ── Per-request AI metrics (one row per AI call) ──────────────────────────
CREATE TABLE IF NOT EXISTS ai_request_metric (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    request_id          VARCHAR(64)     NOT NULL,
    ai_provider         VARCHAR(32)     NOT NULL,
    model_name          VARCHAR(64),
    original_question   TEXT,
    db_type             VARCHAR(32),
    -- Token tracking
    input_tokens        INT             DEFAULT 0,
    output_tokens       INT             DEFAULT 0,
    total_tokens        INT             DEFAULT 0,
    -- Performance
    latency_ms          BIGINT          DEFAULT 0,
    -- Outcome
    success             BOOLEAN         NOT NULL DEFAULT TRUE,
    fallback_triggered  BOOLEAN         DEFAULT FALSE,
    cache_hit           BOOLEAN         DEFAULT FALSE,
    error_code          VARCHAR(64),
    -- Cost (USD, computed from tokens × price_per_1k)
    estimated_cost_usd  DECIMAL(10, 6)  DEFAULT 0.000000,
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    UNIQUE  KEY uq_request_id   (request_id),
    INDEX       idx_provider    (ai_provider),
    INDEX       idx_created_at  (created_at),
    INDEX       idx_success     (success),
    INDEX       idx_db_type     (db_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── Hourly aggregates (pre-computed for fast dashboard queries) ───────────
CREATE TABLE IF NOT EXISTS ai_hourly_aggregate (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    hour_bucket         DATETIME        NOT NULL,    -- truncated to hour
    ai_provider         VARCHAR(32)     NOT NULL,
    db_type             VARCHAR(32),
    -- Counters
    total_requests      INT             DEFAULT 0,
    successful_requests INT             DEFAULT 0,
    failed_requests     INT             DEFAULT 0,
    fallback_count      INT             DEFAULT 0,
    cache_hits          INT             DEFAULT 0,
    -- Tokens
    total_input_tokens  BIGINT          DEFAULT 0,
    total_output_tokens BIGINT          DEFAULT 0,
    -- Latency (ms)
    avg_latency_ms      DECIMAL(10, 2)  DEFAULT 0,
    p95_latency_ms      BIGINT          DEFAULT 0,
    max_latency_ms      BIGINT          DEFAULT 0,
    -- Cost
    total_cost_usd      DECIMAL(12, 6)  DEFAULT 0,

    PRIMARY KEY (id),
    UNIQUE KEY uq_bucket_provider (hour_bucket, ai_provider, db_type),
    INDEX idx_hour_bucket  (hour_bucket),
    INDEX idx_provider     (ai_provider)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── MCP execution metrics (DB-level performance tracking) ─────────────────
CREATE TABLE IF NOT EXISTS db_execution_metric (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    request_id          VARCHAR(64),
    db_type             VARCHAR(32)     NOT NULL,
    success             BOOLEAN         NOT NULL DEFAULT TRUE,
    execution_time_ms   BIGINT          DEFAULT 0,
    row_count           INT             DEFAULT 0,
    connector_cache_hit BOOLEAN         DEFAULT FALSE,
    error_code          VARCHAR(64),
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    INDEX idx_db_type    (db_type),
    INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
