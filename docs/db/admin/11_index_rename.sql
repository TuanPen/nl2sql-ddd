-- 11 索引改名：ix_query_log_triage → ix_query_log_failed_new

DROP INDEX IF EXISTS ix_query_log_triage;

CREATE INDEX IF NOT EXISTS ix_query_log_failed_new
    ON query_log (dataset_id, created_at DESC)
 WHERE outcome <> 'OK' AND triage_status = 'NEW';
