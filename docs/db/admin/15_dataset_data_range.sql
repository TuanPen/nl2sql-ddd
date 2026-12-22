-- 数据集的数据时间范围：data_from / data_to

ALTER TABLE dataset
    ADD COLUMN IF NOT EXISTS data_from date,
    ADD COLUMN IF NOT EXISTS data_to   date;

COMMENT ON COLUMN dataset.data_from IS
    '本数据集业务数据的最早日期（重建索引时按各指标默认时间列求 MIN 得到）；NULL 表示未知';
COMMENT ON COLUMN dataset.data_to IS
    '本数据集业务数据的最新日期（重建索引时按各指标默认时间列求 MAX 得到）；'
    'NULL 表示未知。相对时间"最近一个月/上个月"以它为基准而不是系统当天';
