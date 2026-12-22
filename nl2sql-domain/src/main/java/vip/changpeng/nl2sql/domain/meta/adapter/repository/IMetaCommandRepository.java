package vip.changpeng.nl2sql.domain.meta.adapter.repository;

import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;

/** 语义层写侧仓储（语义层写路径）。 */
public interface IMetaCommandRepository {

    /** 新增一条指标。 */
    int insertMetric(String datasetCode, Long tenantId, MetaMetricEntity metric);

    /** 更新一条未归档的指标。 */
    int updateMetric(String datasetCode, Long tenantId, MetaMetricEntity metric);

    /** 软删一条指标。 */
    int archiveMetric(String datasetCode, Long tenantId, String code);

    // 整快照保存（管理台补齐）

    /** 用一份完整快照覆盖某个数据集的语义层。 */
    int replaceSnapshot(String datasetCode, Long tenantId,
                        vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate snapshot);

    /** 只把某个数据集的列标记为已确认。 */
    int confirmColumns(String datasetCode, Long tenantId, String tableName);

    int confirmMetrics(String datasetCode, Long tenantId);

    int confirmRelations(String datasetCode, Long tenantId);
}
