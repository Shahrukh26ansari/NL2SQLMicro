-- ══════════════════════════════════════════════════════════════
--  Audit Database Schema  — V1 baseline
--  Managed by Flyway. Never modify directly.
--  Add new columns via V2__*.sql migration files.
-- ══════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS query_audit (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    request_id          VARCHAR(64)     NOT NULL,
    user_id             VARCHAR(128),
    original_question   TEXT,
    ai_provider         VARCHAR(32),
    db_type             VARCHAR(32),
    executed_query      TEXT,
    success             BOOLEAN         NOT NULL DEFAULT TRUE,
    row_count           INT             DEFAULT 0,
    execution_time_ms   BIGINT          DEFAULT 0,
    cache_hit           BOOLEAN         DEFAULT FALSE,
    fallback_triggered  BOOLEAN         DEFAULT FALSE,
    error_code          VARCHAR(64),
    error_message       TEXT,
    source_service      VARCHAR(64),
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    UNIQUE  KEY uq_request_id    (request_id),
    INDEX       idx_user_id      (user_id),
    INDEX       idx_created_at   (created_at),
    INDEX       idx_ai_provider  (ai_provider),
    INDEX       idx_db_type      (db_type),
    INDEX       idx_success      (success)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── System errors ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS system_error_log (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    request_id      VARCHAR(64),
    error_code      VARCHAR(64)     NOT NULL,
    message         TEXT,
    source_service  VARCHAR(64),
    stack_trace     MEDIUMTEXT,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    INDEX idx_error_code     (error_code),
    INDEX idx_source_service (source_service),
    INDEX idx_created_at     (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── Session events ────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS session_event_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    event_type  VARCHAR(32)  NOT NULL,
    user_id     VARCHAR(128) NOT NULL,
    session_id  VARCHAR(64),
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    INDEX idx_user_id    (user_id),
    INDEX idx_event_type (event_type),
    INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── MCP connector events ──────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS mcp_execution_log (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    request_id           VARCHAR(64)  NOT NULL,
    db_type              VARCHAR(32),
    executed_query       TEXT,
    success              BOOLEAN      NOT NULL DEFAULT TRUE,
    row_count            INT          DEFAULT 0,
    execution_time_ms    BIGINT       DEFAULT 0,
    connector_cache_hit  BOOLEAN      DEFAULT FALSE,
    error_code           VARCHAR(64),
    error_message        TEXT,
    service_instance     VARCHAR(128),
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    INDEX idx_request_id (request_id),
    INDEX idx_db_type    (db_type),
    INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
