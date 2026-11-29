-- Existing databases only. New databases are created by Hibernate.
-- Back up chat_messages and the database before running this one-time script.
-- Run after stopping the previous application version.

ALTER TABLE chat_messages
    ADD COLUMN agent_run_id VARCHAR(36) NULL,
    ADD COLUMN agent_context_version INT NULL;

CREATE TABLE agent_context_states (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    context_version INT NOT NULL DEFAULT 0,
    summary_version INT NOT NULL DEFAULT 0,
    rolling_summary LONGTEXT NULL,
    summary_covered_message_id BIGINT NULL,
    summary_covered_message_count INT NOT NULL DEFAULT 0,
    last_run_id VARCHAR(36) NULL,
    last_task_state LONGTEXT NULL,
    last_task_updated_at DATETIME NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    row_version BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_context_session (user_id, session_id),
    KEY idx_agent_context_session (session_id)
);

CREATE TABLE agent_runs (
    id VARCHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    user_message_id BIGINT NULL,
    assistant_message_id BIGINT NULL,
    context_version INT NOT NULL,
    summary_version INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    objective TEXT NULL,
    plan_trace LONGTEXT NULL,
    working_memory LONGTEXT NULL,
    step_count INT NOT NULL DEFAULT 0,
    model VARCHAR(100) NULL,
    max_input_tokens INT NOT NULL DEFAULT 0,
    estimated_input_tokens INT NOT NULL DEFAULT 0,
    prompt_tokens INT NOT NULL DEFAULT 0,
    completion_tokens INT NOT NULL DEFAULT 0,
    total_tokens INT NOT NULL DEFAULT 0,
    error_message TEXT NULL,
    started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at DATETIME NULL,
    PRIMARY KEY (id),
    KEY idx_agent_run_session (user_id, session_id, started_at),
    KEY idx_agent_run_status (status)
);

CREATE TABLE agent_observations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    run_id VARCHAR(36) NOT NULL,
    iteration INT NOT NULL,
    sequence_number INT NOT NULL,
    tool_call_id VARCHAR(120) NULL,
    tool_name VARCHAR(100) NOT NULL,
    arguments_json LONGTEXT NULL,
    success BOOLEAN NOT NULL,
    summary TEXT NULL,
    detail TEXT NULL,
    content LONGTEXT NULL,
    content_chars INT NOT NULL DEFAULT 0,
    estimated_tokens INT NOT NULL DEFAULT 0,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_agent_observation_run (run_id, sequence_number)
);

CREATE TABLE agent_context_snapshots (
    id BIGINT NOT NULL AUTO_INCREMENT,
    run_id VARCHAR(36) NOT NULL,
    iteration INT NOT NULL,
    context_version INT NOT NULL,
    model VARCHAR(100) NULL,
    estimated_input_tokens INT NOT NULL DEFAULT 0,
    actual_prompt_tokens INT NOT NULL DEFAULT 0,
    actual_completion_tokens INT NOT NULL DEFAULT 0,
    message_count INT NOT NULL DEFAULT 0,
    request_hash VARCHAR(64) NULL,
    messages_json LONGTEXT NULL,
    tools_json LONGTEXT NULL,
    sections_json TEXT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_agent_context_snapshot_run (run_id, iteration)
);
