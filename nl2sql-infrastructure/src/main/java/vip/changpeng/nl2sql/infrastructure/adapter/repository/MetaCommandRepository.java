package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaCommandRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IMetaDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaColumnPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaMetricPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaRelationPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaTablePO;

import java.util.ArrayList;
import java.util.List;

/** 语义层写侧仓储实现：实体 → PO，交给 DAO。 */
@Repository
public class MetaCommandRepository implements IMetaCommandRepository {

    /** 与读侧 array_to_string(..., '|') 保持同一个分隔符 */
    private static final String ARRAY_DELIMITER = "|";

    @Resource
    private IMetaDao metaDao;

    @Resource
    private ObjectMapper objectMapper;

    @Override
    public int insertMetric(String datasetCode, Long tenantId, MetaMetricEntity metric) {
        return metaDao.insertMetric(toMetricPO(datasetCode, tenantId, metric));
    }

    @Override
    public int updateMetric(String datasetCode, Long tenantId, MetaMetricEntity metric) {
        return metaDao.updateMetric(toMetricPO(datasetCode, tenantId, metric));
    }

    @Override
    public int archiveMetric(String datasetCode, Long tenantId, String code) {
        return metaDao.archiveMetric(datasetCode, code, tenantId);
    }

    /** 实体 → PO。 */
    private MetaMetricPO toMetricPO(String datasetCode, Long tenantId, MetaMetricEntity metric) {
        MetricCaliberVO caliber = metric.getCaliber() == null
                ? MetricCaliberVO.empty() : metric.getCaliber();
        ReviewStatusEnumVO reviewStatus = metric.getReviewStatus();
        boolean reviewed = reviewStatus == null || reviewStatus.isConfirmed();

        MetaMetricPO po = new MetaMetricPO();
        po.setDatasetId(datasetCode);
        po.setTenantId(tenantId);
        po.setCode(metric.getCode());
        po.setBizName(metric.getBizName());
        po.setExpr(metric.getExpr());
        po.setRequires(joinArray(metric.getRequires()));
        po.setAliases(joinArray(metric.getAliases()));
        po.setBaseFilter(caliber.getBaseFilter());
        po.setCaliberDesc(caliber.getCaliberDesc());
        po.setUnit(metric.getUnit());
        po.setDescription(metric.getDescription());
        po.setDefaultTimeCol(metric.getDefaultTimeCol());
        po.setPriority(metric.priorityOrZero());
        po.setReviewed(reviewed);
        return po;
    }

    /** 列表 → '|' 拼接串（null 与空白项都丢掉）。 */
    private String joinArray(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.stream()
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .reduce((left, right) -> left + ARRAY_DELIMITER + right)
                .orElse("");
    }

    // 整快照保存（管理台补齐）

    @Override
    public int replaceSnapshot(String datasetCode, Long tenantId,
                               SemanticModelAggregate snapshot) {
        List<MetaTableEntity> tables = snapshot == null ? List.of() : snapshot.getTables();
        List<MetaMetricEntity> metrics = snapshot == null ? List.of() : snapshot.getMetrics();
        List<MetaRelationEntity> relations = snapshot == null ? List.of() : snapshot.getRelations();

        int touched = 0;

        // ── 表与列 ──────────────────────────────────────────────────────── 顺序不能换：先 upsert 表（父行）。
        List<String> tableNames = new ArrayList<>();
        for (MetaTableEntity table : tables) {
            if (StringUtils.isBlank(table.getName())) {
                // 无名表直接跳过而不是抛：前端编辑器允许新增空行， 提交时带着它意味着"这行没填完"。
                continue;
            }
            tableNames.add(table.getName());
            touched += metaDao.upsertTable(toTablePO(datasetCode, tenantId, table));

            List<String> columnNames = new ArrayList<>();
            for (MetaColumnEntity column : table.getColumns()) {
                if (StringUtils.isBlank(column.getName())) {
                    continue;
                }
                columnNames.add(column.getName());
                touched += metaDao.upsertColumn(
                        toColumnPO(datasetCode, tenantId, table.getName(), column));
            }
            // 本表里被删掉的列
            if (columnNames.isEmpty()) {
                touched += metaDao.deleteAllColumnsOfTable(datasetCode, tenantId, table.getName());
            } else {
                touched += metaDao.deleteColumnsNotIn(datasetCode, tenantId, table.getName(), columnNames);
            }
        }
        // 整个快照里被删掉的表（连同其列）
        if (tableNames.isEmpty()) {
            touched += metaDao.deleteAllTables(datasetCode, tenantId);
        } else {
            touched += metaDao.deleteTablesNotIn(datasetCode, tenantId, tableNames);
        }

        // ── 指标 ──────────────────────────────────────────────────────────
        List<String> metricCodes = new ArrayList<>();
        for (MetaMetricEntity metric : metrics) {
            if (StringUtils.isBlank(metric.getCode())) {
                continue;
            }
            metricCodes.add(metric.getCode());
            touched += metaDao.upsertMetric(toMetricPO(datasetCode, tenantId, metric));
        }
        if (metricCodes.isEmpty()) {
            touched += metaDao.deleteAllMetrics(datasetCode, tenantId);
        } else {
            touched += metaDao.deleteMetricsNotIn(datasetCode, tenantId, metricCodes);
        }

        // ── 关系 ──────────────────────────────────────────────────────────
        List<String> relKeys = new ArrayList<>();
        for (MetaRelationEntity relation : relations) {
            if (StringUtils.isAnyBlank(relation.getLeftTable(), relation.getLeftColumn(),
                    relation.getRightTable(), relation.getRightColumn())) {
                // 四个端点缺一个就不是一条合法关系。
                continue;
            }
            relKeys.add(relKey(relation));
            touched += metaDao.upsertRelation(toRelationPO(datasetCode, tenantId, relation));
        }
        if (relKeys.isEmpty()) {
            touched += metaDao.deleteAllRelations(datasetCode, tenantId);
        } else {
            touched += metaDao.deleteRelationsNotIn(datasetCode, tenantId, relKeys);
        }

        return touched;
    }

    @Override
    public int confirmColumns(String datasetCode, Long tenantId, String tableName) {
        return metaDao.confirmColumns(datasetCode, tenantId, StringUtils.trimToNull(tableName));
    }

    @Override
    public int confirmMetrics(String datasetCode, Long tenantId) {
        return metaDao.confirmMetrics(datasetCode, tenantId);
    }

    @Override
    public int confirmRelations(String datasetCode, Long tenantId) {
        return metaDao.confirmRelations(datasetCode, tenantId);
    }

    /** 关系的自然键。 */
    private String relKey(MetaRelationEntity relation) {
        return relation.getLeftTable() + ARRAY_DELIMITER + relation.getLeftColumn()
                + ARRAY_DELIMITER + relation.getRightTable() + ARRAY_DELIMITER + relation.getRightColumn();
    }

    private MetaTablePO toTablePO(String datasetCode, Long tenantId, MetaTableEntity table) {
        ReviewStatusEnumVO reviewStatus = table.getReviewStatus();
        MetaTablePO po = new MetaTablePO();
        po.setDatasetId(datasetCode);
        po.setTenantId(tenantId);
        po.setName(table.getName());
        po.setBizName(table.getBizName());
        po.setDescription(table.getDescription());
        po.setAliases(joinArray(table.getAliases()));
        po.setOrd(table.getOrd() == null ? 0 : table.getOrd());
        po.setGrain(table.getGrain());
        // 为空按 true：新内省出来的表默认可问，否则用户得逐张手动勾
        po.setQueryable(table.getQueryable() == null || table.getQueryable());
        po.setSensitive(table.getSensitive() != null && table.getSensitive());
        po.setReviewed(reviewStatus == null || reviewStatus.isConfirmed());
        return po;
    }

    private MetaColumnPO toColumnPO(String datasetCode, Long tenantId, String tableName,
                                    MetaColumnEntity column) {
        ReviewStatusEnumVO reviewStatus = column.getReviewStatus();
        MetaColumnPO po = new MetaColumnPO();
        po.setDatasetId(datasetCode);
        po.setTenantId(tenantId);
        po.setTableName(tableName);
        po.setName(column.getName());
        po.setBizName(column.getBizName());
        po.setDataType(column.getDataType());
        // 角色为空按 DIM 落库：枚举的角色会参与"能不能做维度"的判断， 给 null 会让那一列在拼 SQL 时被当成"角色不明"而跳过
        po.setRole(column.getRole() == null ? ColumnRoleEnumVO.DIM.getCode() : column.getRole().getCode());
        po.setDescription(column.getDescription());
        po.setAliases(joinArray(column.getAliases()));
        po.setOptions(writeJson(column.getOptions()));
        po.setOrd(column.getOrd() == null ? 0 : column.getOrd());
        po.setQueryable(column.getQueryable() == null || column.getQueryable());
        po.setUnit(column.getUnit());
        po.setNullable(column.getNullable() != null && column.getNullable());
        po.setSampleValues(writeJson(column.getSampleValues()));
        po.setSensitive(column.getSensitive() != null && column.getSensitive());
        po.setReviewed(reviewStatus == null || reviewStatus.isConfirmed());
        return po;
    }

    private MetaRelationPO toRelationPO(String datasetCode, Long tenantId, MetaRelationEntity relation) {
        ReviewStatusEnumVO reviewStatus = relation.getReviewStatus();
        MetaRelationPO po = new MetaRelationPO();
        po.setDatasetId(datasetCode);
        po.setTenantId(tenantId);
        po.setLeftTable(relation.getLeftTable());
        po.setLeftColumn(relation.getLeftColumn());
        po.setRightTable(relation.getRightTable());
        po.setRightColumn(relation.getRightColumn());
        // 基数为空按多对一：这是最常见的连接（明细 → 主数据）。
        po.setRelType(relation.getRelType() == null
                ? RelationTypeEnumVO.MANY_TO_ONE.getCode() : relation.getRelType().getCode());
        po.setDescription(relation.getDescription());
        po.setReviewed(reviewStatus == null || reviewStatus.isConfirmed());
        return po;
    }

    /** Map / List → JSON 文本（jsonb 列用）。 */
    private String writeJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.util.Collection<?> c && c.isEmpty()) {
            return null;
        }
        if (value instanceof java.util.Map<?, ?> m && m.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            // 序列化失败只可能是字段里有不可序列化的值（代码缺陷）。
            throw new IllegalStateException("元数据字段无法序列化: " + e.getMessage(), e);
        }
    }
}
