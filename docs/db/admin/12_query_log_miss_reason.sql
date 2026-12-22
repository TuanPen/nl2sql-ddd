-- 12 未命中归因：query_log.cache_miss_reason + 问句探查索引

ALTER TABLE query_log ADD COLUMN IF NOT EXISTS cache_miss_reason TEXT;

COMMENT ON COLUMN query_log.cache_miss_reason IS
    '计划缓存未命中原因（CacheMissReasonEnumVO 的 code）。NULL = 命中或未走到缓存判定';

-- 归因要按"同数据集 + 同租户 + 同问句"反查历史行，找当前配置最接近的那一条差在哪一维。
CREATE INDEX IF NOT EXISTS ix_spc_question
    ON semantic_plan_cache (dataset_code, tenant_id, question_norm);
