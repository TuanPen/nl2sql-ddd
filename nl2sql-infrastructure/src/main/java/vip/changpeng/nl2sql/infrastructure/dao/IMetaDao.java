package vip.changpeng.nl2sql.infrastructure.dao;

import org.apache.ibatis.annotations.Param;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaColumnPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaMetricPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaRelationPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaTablePO;

import java.util.List;

/** 语义层数据访问：按数据集一次性读出表、列、指标、关系。 */
public interface IMetaDao {

    List<MetaTablePO> selectTables(@Param("datasetCode") String datasetCode,
                                   @Param("tenantId") Long tenantId);

    List<MetaColumnPO> selectColumns(@Param("datasetCode") String datasetCode,
                                     @Param("tenantId") Long tenantId);

    List<MetaMetricPO> selectMetrics(@Param("datasetCode") String datasetCode,
                                     @Param("tenantId") Long tenantId);

    List<MetaRelationPO> selectRelations(@Param("datasetCode") String datasetCode,
                                         @Param("tenantId") Long tenantId);

    /** 新增一条指标。 */
    int insertMetric(@Param("metric") MetaMetricPO metric);

    /** 按「数据集 + 编码 + 租户」更新一条未归档的指标。 */
    int updateMetric(@Param("metric") MetaMetricPO metric);

    /** 软删（置 archived = true）。 */
    int archiveMetric(@Param("datasetCode") String datasetCode,
                      @Param("code") String code,
                      @Param("tenantId") Long tenantId);

    /** 语义层指纹：四个元数据表的行数与最后更新时间折成的 md5。 */
    String selectSemanticDigest(@Param("datasetCode") String datasetCode,
                                @Param("tenantId") Long tenantId);

    // 整快照写入（管理台补齐）

    /** 按自然键 upsert 一张表。 */
    int upsertTable(@Param("table") MetaTablePO table);

    /** 按自然键 upsert 一列。 */
    int upsertColumn(@Param("column") MetaColumnPO column);

    /** 按自然键 upsert 一条指标 */
    int upsertMetric(@Param("metric") MetaMetricPO metric);

    /** 按自然键 upsert 一条关系 */
    int upsertRelation(@Param("relation") MetaRelationPO relation);

    /** 删掉本次快照里没有的表（按名字集合）。 */
    int deleteTablesNotIn(@Param("datasetCode") String datasetCode,
                          @Param("tenantId") Long tenantId,
                          @Param("names") java.util.List<String> names);

    int deleteAllTables(@Param("datasetCode") String datasetCode,
                        @Param("tenantId") Long tenantId);

    /** 删掉不在本次快照里的列。 */
    int deleteColumnsNotIn(@Param("datasetCode") String datasetCode,
                           @Param("tenantId") Long tenantId,
                           @Param("tableName") String tableName,
                           @Param("names") java.util.List<String> names);

    int deleteAllColumnsOfTable(@Param("datasetCode") String datasetCode,
                                @Param("tenantId") Long tenantId,
                                @Param("tableName") String tableName);

    /** 删掉不在本次快照里的指标（按 code 集合） */
    int deleteMetricsNotIn(@Param("datasetCode") String datasetCode,
                           @Param("tenantId") Long tenantId,
                           @Param("codes") java.util.List<String> codes);

    int deleteAllMetrics(@Param("datasetCode") String datasetCode,
                         @Param("tenantId") Long tenantId);

    /** 删掉不在本次快照里的关系 */
    int deleteRelationsNotIn(@Param("datasetCode") String datasetCode,
                             @Param("tenantId") Long tenantId,
                             @Param("keys") java.util.List<String> keys);

    int deleteAllRelations(@Param("datasetCode") String datasetCode,
                           @Param("tenantId") Long tenantId);

    /** 只改确认标记（columns|metrics|relations/confirm 用）。 */
    int confirmColumns(@Param("datasetCode") String datasetCode,
                       @Param("tenantId") Long tenantId,
                       @Param("tableName") String tableName);

    int confirmMetrics(@Param("datasetCode") String datasetCode,
                       @Param("tenantId") Long tenantId);

    int confirmRelations(@Param("datasetCode") String datasetCode,
                         @Param("tenantId") Long tenantId);

    /** 索引是否落后于元数据（时间比较）。 */
    Boolean selectIndexStale(@Param("datasetCode") String datasetCode,
                             @Param("tenantId") Long tenantId);
}
