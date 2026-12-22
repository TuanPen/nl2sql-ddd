package vip.changpeng.nl2sql.cases.meta.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IIntrospectCase;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.adapter.port.ISchemaIntrospectPort;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 内省并合并进当前语义层。 */
@Slf4j
@Service
public class IntrospectCaseImpl implements IIntrospectCase {

    private final ISchemaIntrospectPort introspectPort;

    private final IDatasourceRepository datasourceRepository;

    private final IMetaSnapshotCase snapshotCase;

    private final DatasetGuard datasetGuard;

    public IntrospectCaseImpl(ISchemaIntrospectPort introspectPort,
                              IDatasourceRepository datasourceRepository,
                              IMetaSnapshotCase snapshotCase,
                              DatasetGuard datasetGuard) {
        this.introspectPort = introspectPort;
        this.datasourceRepository = datasourceRepository;
        this.snapshotCase = snapshotCase;
        this.datasetGuard = datasetGuard;
    }

    @Override
    public MergeResult introspect(String datasetCode, Long actingTenantId,
                                  boolean withSamples, String schema) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        DatasourceEntity datasource = datasourceRepository.findById(dataset.getDatasourceId());
        if (datasource == null || !datasource.usable()) {
            throw new AppException(MetaErrorStageEnumVO.CONFIG.getCode(),
                    "数据集绑定的数据源不可用",
                    "先检查数据源配置与启用状态，再内省");
        }

        List<ISchemaIntrospectPort.IntrospectedTable> scanned;
        try {
            scanned = introspectPort.introspect(datasource, schema, withSamples);
        } catch (RuntimeException e) {
            // 内省失败要如实上报：客户库连不上、账号没权限、主密钥轮换—— 三种原因的处置完全不同，不能都变成"内省失败"
            log.warn("内省失败: dataset={} err={}", datasetCode, e.getMessage());
            throw new AppException(MetaErrorStageEnumVO.CONFIG.getCode(),
                    "读取表结构失败：" + e.getMessage(),
                    "检查数据源连接与账号权限；持续失败请看服务端日志");
        }

        // 当前已标注的语义层（作为合并基底）
        MetaSnapshotDTO current = snapshotCase.load(datasetCode, actingTenantId);
        Map<String, MetaSnapshotDTO.Table> existing = new LinkedHashMap<>();
        for (MetaSnapshotDTO.Table table : current.getTables()) {
            existing.put(lower(table.getName()), table);
        }

        int addedTables = 0;
        int addedColumns = 0;
        List<MetaSnapshotDTO.Table> merged = new ArrayList<>();

        for (ISchemaIntrospectPort.IntrospectedTable scannedTable : scanned) {
            MetaSnapshotDTO.Table old = existing.remove(lower(scannedTable.getName()));
            if (old == null) {
                // 新表：整张新建，业务名取 DDL 注释的短名（没注释才用表名占位）
                merged.add(newTable(scannedTable));
                addedTables++;
                addedColumns += scannedTable.getColumns().size();
                continue;
            }
            // 已存在的表：只在客观字段上更新，人工标注原样保留 用单元素数组带出"本表新增了几列"：Java 没有多返回值， 而用成员变量会让并发内省互相污染
            int[] tableAdded = new int[]{0};
            merged.add(mergeTable(old, scannedTable, tableAdded));
            addedColumns += tableAdded[0];
        }

        // 语义层有、库里没读到 → 原样保留。
        merged.addAll(existing.values());

        MetaSnapshotDTO snapshot = MetaSnapshotDTO.builder()
                .tables(merged)
                .metrics(current.getMetrics())
                .relations(current.getRelations())
                .build();

        log.info("内省完成: dataset={} 读到表={} 新增表={} 新增列={}",
                datasetCode, scanned.size(), addedTables, addedColumns);
        return MergeResult.builder()
                .snapshot(snapshot)
                .addedTables(addedTables)
                .addedColumns(addedColumns)
                .scannedTables(scanned.size())
                .build();
    }

    /** 合并一张已存在的表。 */
    private MetaSnapshotDTO.Table mergeTable(MetaSnapshotDTO.Table old,
                                             ISchemaIntrospectPort.IntrospectedTable scanned,
                                             int[] addedCounter) {
        Map<String, MetaSnapshotDTO.Column> oldColumns = new LinkedHashMap<>();
        for (MetaSnapshotDTO.Column column : old.getColumns()) {
            oldColumns.put(lower(column.getName()), column);
        }

        List<MetaSnapshotDTO.Column> columns = new ArrayList<>();
        for (ISchemaIntrospectPort.IntrospectedColumn scannedColumn : scanned.getColumns()) {
            MetaSnapshotDTO.Column existing = oldColumns.remove(lower(scannedColumn.getName()));
            if (existing == null) {
                columns.add(newColumn(scannedColumn));
                addedCounter[0]++;
            } else {
                columns.add(mergeColumn(existing, scannedColumn));
            }
        }
        // 库里没有但语义层有的列：保留
        columns.addAll(oldColumns.values());

        return MetaSnapshotDTO.Table.builder()
                .name(old.getName())
                // 人工标注过的业务名一个字都不改；没标过（bizName == 物理名）才用 DDL 注释回填
                .bizName(refreshBizName(old.getBizName(), old.getName(), scanned.getComment()))
                .description(StringUtils.defaultIfBlank(old.getDescription(), scanned.getComment()))
                .aliases(old.getAliases())
                .grain(old.getGrain())
                .ord(old.getOrd())
                .queryable(old.getQueryable())
                .sensitive(old.getSensitive())
                .reviewStatus(old.getReviewStatus())
                .columns(columns)
                .build();
    }

    /** 合并一列。 */
    private MetaSnapshotDTO.Column mergeColumn(MetaSnapshotDTO.Column old,
                                               ISchemaIntrospectPort.IntrospectedColumn scanned) {
        return MetaSnapshotDTO.Column.builder()
                .tableName(old.getTableName())
                .name(old.getName())
                .bizName(refreshBizName(old.getBizName(), old.getName(), scanned.getComment()))
                .dataType(StringUtils.defaultIfBlank(scanned.getDataType(), old.getDataType()))
                .role(old.getRole())
                .description(StringUtils.defaultIfBlank(old.getDescription(), scanned.getComment()))
                .aliases(old.getAliases())
                .options(old.getOptions())
                .ord(old.getOrd())
                .queryable(old.getQueryable())
                .unit(old.getUnit())
                .nullable(scanned.isNullable())
                .sampleValues(scanned.getSampleValues() == null || scanned.getSampleValues().isEmpty()
                        ? old.getSampleValues() : scanned.getSampleValues())
                .sensitive(old.getSensitive())
                .reviewStatus(old.getReviewStatus())
                .build();
    }

    private MetaSnapshotDTO.Table newTable(ISchemaIntrospectPort.IntrospectedTable scanned) {
        List<MetaSnapshotDTO.Column> columns = new ArrayList<>();
        int ord = 0;
        for (ISchemaIntrospectPort.IntrospectedColumn column : scanned.getColumns()) {
            MetaSnapshotDTO.Column dto = newColumn(column);
            dto.setOrd(ord++);
            columns.add(dto);
        }
        return MetaSnapshotDTO.Table.builder()
                .name(scanned.getName())
                // 业务名取 DDL 注释的短名；没写注释才退回物理名， 避免编辑器里出现一片空白单元格，分不清"没填"与"加载失败"
                .bizName(shortBizName(scanned.getComment(), scanned.getName()))
                .description(scanned.getComment())
                .aliases(List.of())
                .ord(0)
                .grain(null)
                .queryable(true)
                .sensitive(false)
                .reviewStatus("PENDING")
                .columns(columns)
                .build();
    }

    private MetaSnapshotDTO.Column newColumn(ISchemaIntrospectPort.IntrospectedColumn scanned) {
        return MetaSnapshotDTO.Column.builder()
                .name(scanned.getName())
                .bizName(shortBizName(scanned.getComment(), scanned.getName()))
                .dataType(scanned.getDataType())
                // 主键标 ID，其余先按 DIM：DIM 是最保守的可用值（能筛不能算）。
                .role(scanned.isPrimaryKey() ? "ID" : "DIM")
                .description(scanned.getComment())
                .aliases(List.of())
                .options(null)
                .ord(0)
                .queryable(true)
                .nullable(scanned.isNullable())
                .sampleValues(scanned.getSampleValues())
                .sensitive(false)
                .reviewStatus("PENDING")
                .build();
    }

    /** 从 DDL 注释里取「短业务名」。 */
    private String shortBizName(String comment, String fallback) {
        if (StringUtils.isBlank(comment)) {
            return fallback;
        }
        String head = comment.split("[：:，,；;\\n]", 2)[0].trim();
        return head.isEmpty() || head.length() > 24 ? fallback : head;
    }

    /** 合并时是否用注释回填业务名。 */
    private String refreshBizName(String oldBizName, String name, String comment) {
        if (StringUtils.isNotBlank(oldBizName) && !StringUtils.equals(oldBizName, name)) {
            return oldBizName;
        }
        return shortBizName(comment, name);
    }

    private String lower(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT);
    }
}
