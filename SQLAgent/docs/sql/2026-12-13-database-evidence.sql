-- After the usage dashboard and retrieval diagnostics migrations. For existing MySQL deployments,
-- run once if these columns do not exist (also check if Hibernate ddl-auto=update was used).
-- Leave old turns NULL: missing counters are not known zeros. No business data, no new table.
ALTER TABLE analytics_turn
    ADD COLUMN db_evidence_count INT NULL,
    ADD COLUMN db_reuse_count INT NULL;
