-- MySQL 8. Run once before deploying the updated backend (ddl-auto=validate/none).
-- No foreign keys to chat content; no backfill. All analytics timestamps are Shanghai wall time.
ALTER TABLE chat_sessions ADD COLUMN knowledge_base_disabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE chat_messages ADD COLUMN knowledge_status VARCHAR(16) NULL;
ALTER TABLE chat_messages ADD COLUMN knowledge_fragments INT NULL;

CREATE TABLE analytics_epoch (
    id INT NOT NULL PRIMARY KEY,
    started_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE analytics_session (
    session_id BIGINT NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    tracked_at DATETIME(6) NOT NULL,
    existing_session BOOLEAN NOT NULL,
    deleted_at DATETIME(6) NULL,
    INDEX idx_as_user (user_id,session_id)
) ENGINE=InnoDB;

CREATE TABLE analytics_turn (
    turn_id BIGINT NOT NULL PRIMARY KEY,
    session_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    accepted_at DATETIME(6) NOT NULL,
    activity_day DATE NOT NULL,
    kb_mode VARCHAR(16) NOT NULL,
    turn_state VARCHAR(16) NOT NULL,
    INDEX idx_at_day (activity_day,user_id,session_id),
    INDEX idx_at_user (user_id,activity_day),
    INDEX idx_at_session (session_id,activity_day,turn_id)
) ENGINE=InnoDB;

CREATE TABLE analytics_call (
    call_id VARCHAR(36) NOT NULL PRIMARY KEY,
    turn_id BIGINT NOT NULL,
    provider VARCHAR(16) NOT NULL,
    purpose VARCHAR(20) NOT NULL,
    model_name VARCHAR(128) NULL,
    request_id VARCHAR(191) NULL,
    receipt_key VARCHAR(64) NULL,
    started_at DATETIME(6) NOT NULL,
    elapsed_ms BIGINT NULL,
    call_state VARCHAR(16) NOT NULL,
    prompt_tokens BIGINT NULL,
    completion_tokens BIGINT NULL,
    total_tokens BIGINT NULL,
    cache_hit_tokens BIGINT NULL,
    cache_miss_tokens BIGINT NULL,
    fragment_count INT NULL,
    usable_fragments INT NULL,
    INDEX idx_ac_turn (turn_id,started_at),
    UNIQUE KEY uk_ac_receipt (receipt_key)
) ENGINE=InnoDB;
