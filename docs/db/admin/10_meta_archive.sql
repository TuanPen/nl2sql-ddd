-- 语义层软删（语义层写路径）

ALTER TABLE IF EXISTS meta_metric ADD COLUMN IF NOT EXISTS archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE IF EXISTS meta_column ADD COLUMN IF NOT EXISTS archived BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN meta_metric.archived IS '软删标记：true 后不再进语义模型快照，历史问答仍可回溯';
COMMENT ON COLUMN meta_column.archived IS '软删标记：true 后不再进语义模型快照，历史问答仍可回溯';
