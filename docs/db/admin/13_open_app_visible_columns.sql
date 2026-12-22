-- 开放应用按列裁剪：visible_columns

ALTER TABLE open_app
    ADD COLUMN IF NOT EXISTS visible_columns text[] NOT NULL DEFAULT '{}';

COMMENT ON COLUMN open_app.visible_columns IS
    '第三方可见列白名单（结果列的中文表头或原始别名）。空数组=不限制；非空=只下发这些列。仅影响 /openapi/v1/ask，管理台与内部问答不受影响';
