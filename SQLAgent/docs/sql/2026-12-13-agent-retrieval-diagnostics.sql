-- Incremental migration, AFTER 2026-12-13-usage-dashboard.sql. Run once on an existing dashboard schema.
-- Nullable by design: old rows do not establish a stop reason or a number of distinct new passages.
ALTER TABLE analytics_turn ADD COLUMN stop_reason VARCHAR(32) NULL;
ALTER TABLE analytics_turn ADD COLUMN kb_stop_reason VARCHAR(32) NULL;
ALTER TABLE analytics_call ADD COLUMN new_fragments INT NULL;
