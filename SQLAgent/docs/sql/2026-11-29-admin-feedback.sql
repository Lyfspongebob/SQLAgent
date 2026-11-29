-- Existing databases only. New local databases are created by Hibernate.
-- Back up sql_agent_users, user_feedback and related tables before running.
-- Run once, after stopping the previous application version.

ALTER TABLE sql_agent_users
    ADD COLUMN user_role VARCHAR(20) NOT NULL DEFAULT 'USER'
    AFTER nickname;

ALTER TABLE user_feedback
    ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN resolution_note TEXT NULL,
    ADD COLUMN resolved_by BIGINT NULL,
    ADD COLUMN resolved_at DATETIME NULL,
    ADD COLUMN version BIGINT NULL;

CREATE INDEX idx_feedback_status_time
    ON user_feedback (status, create_time);

CREATE TABLE feedback_audit_logs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    feedback_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL,
    from_status VARCHAR(20) NOT NULL,
    to_status VARCHAR(20) NOT NULL,
    note TEXT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_feedback_audit_feedback (feedback_id),
    INDEX idx_feedback_audit_actor (actor_user_id)
);
