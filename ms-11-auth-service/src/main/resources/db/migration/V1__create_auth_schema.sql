-- ══════════════════════════════════════════════════════════════
--  Auth Service Database Schema — V1 baseline
-- ══════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS users (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    username     VARCHAR(64)  NOT NULL,
    email        VARCHAR(255) NOT NULL,
    password     VARCHAR(255) NOT NULL,   -- BCrypt hash
    role         VARCHAR(32)  NOT NULL DEFAULT 'USER',  -- ADMIN | ANALYST | USER
    enabled      BOOLEAN      NOT NULL DEFAULT TRUE,
    locked       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    last_login   DATETIME(3),

    PRIMARY KEY (id),
    UNIQUE KEY uq_username (username),
    UNIQUE KEY uq_email    (email),
    INDEX idx_role         (role),
    INDEX idx_enabled      (enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── Refresh tokens ────────────────────────────────────────────────────────
-- Stored so tokens can be revoked (logout) before natural expiry.
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    token_hash  VARCHAR(255) NOT NULL,   -- SHA-256 of the raw token
    expires_at  DATETIME(3)  NOT NULL,
    revoked     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ip_address  VARCHAR(64),
    user_agent  VARCHAR(512),

    PRIMARY KEY (id),
    UNIQUE KEY uq_token_hash (token_hash),
    INDEX idx_user_id        (user_id),
    INDEX idx_expires_at     (expires_at),
    CONSTRAINT fk_rt_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ── Login audit log ───────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS login_events (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    username   VARCHAR(64)  NOT NULL,
    event_type VARCHAR(32)  NOT NULL,   -- LOGIN_SUCCESS | LOGIN_FAILURE | LOGOUT | TOKEN_REFRESH
    ip_address VARCHAR(64),
    user_agent VARCHAR(512),
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    INDEX idx_le_username   (username),
    INDEX idx_le_event_type (event_type),
    INDEX idx_le_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
