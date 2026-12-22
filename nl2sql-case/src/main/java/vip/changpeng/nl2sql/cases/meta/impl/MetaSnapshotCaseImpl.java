package vip.changpeng.nl2sql.cases.meta.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.api.dto.admin.MetaSnapshotDTO;
import vip.changpeng.nl2sql.api.dto.admin.MetaValidateResultDTO;
import vip.changpeng.nl2sql.api.error.MetaErrorStageEnumVO;
import vip.changpeng.nl2sql.cases.meta.IMetaSnapshotCase;
import vip.changpeng.nl2sql.cases.support.DatasetGuard;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasetEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaCommandRepository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateIssueVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaValidateService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 语义层快照读写。 */
@Slf4j
@Service
public class MetaSnapshotCaseImpl implements IMetaSnapshotCase {

    private final IMetaRepository metaRepository;

    private final IMetaCommandRepository commandRepository;

    private final IMetaValidateService validateService;

    private final DatasetGuard datasetGuard;

    public MetaSnapshotCaseImpl(IMetaRepository metaRepository,
                                IMetaCommandRepository commandRepository,
                                IMetaValidateService validateService,
                                DatasetGuard datasetGuard) {
        this.metaRepository = metaRepository;
        this.commandRepository = commandRepository;
        this.validateService = validateService;
        this.datasetGuard = datasetGuard;
    }

    @Override
    public MetaSnapshotDTO load(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        SemanticModelAggregate model = metaRepository.load(dataset.getCode(), dataset.getTenantId());
        return toDTO(dataset.getCode(), model);
    }

    @Override
    public int save(String datasetCode, Long actingTenantId, MetaSnapshotDTO snapshot) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        if (snapshot == null) {
            // 空 body 不能当成"清空语义层"：那是一次不可撤销的删除。
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "缺少请求体", "提交 {tables, metrics, relations} 三段");
        }
        SemanticModelAggregate target = toAggregate(dataset.getCode(), snapshot);
        int touched = commandRepository.replaceSnapshot(
                dataset.getCode(), dataset.getTenantId(), target);
        log.info("语义层快照已保存: dataset={} tenant={} 影响行数={} 表={} 指标={} 关系={}",
                dataset.getCode(), dataset.getTenantId(), touched,
                target.getTables().size(), target.getMetrics().size(), target.getRelations().size());
        return touched;
    }

    @Override
    public MetaValidateResultDTO validate(String datasetCode, Long actingTenantId, MetaSnapshotDTO snapshot) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        if (snapshot == null) {
            throw new AppException(MetaErrorStageEnumVO.INPUT.getCode(),
                    "缺少请求体", "提交 {tables, metrics, relations} 三段");
        }
        // 验的是"传进来的这份"，不是库里那份：前端要看的正是"我改完这版有没有问题"。
        MetaValidateResultVO report = validateService.validate(toAggregate(dataset.getCode(), snapshot));
        return toValidateDTO(report);
    }

    /** 领域报告 → DTO，按 severity 分组。 */
    private MetaValidateResultDTO toValidateDTO(MetaValidateResultVO report) {
        MetaValidateResultDTO dto = MetaValidateResultDTO.builder()
                .datasetCode(report == null ? null : report.getDatasetCode())
                .build();
        if (report == null || report.getIssues() == null) {
            return dto;
        }
        for (MetaValidateIssueVO issue : report.getIssues()) {
            MetaValidateResultDTO.Issue item = MetaValidateResultDTO.Issue.builder()
                    .target(issue.getTarget())
                    .message(issue.getMessage())
                    .severity(issue.getSeverity() == null ? null : issue.getSeverity().getCode())
                    .build();
            if (issue.getSeverity() != null && "warn".equalsIgnoreCase(issue.getSeverity().getCode())) {
                dto.getWarnings().add(item);
            } else {
                dto.getErrors().add(item);
            }
        }
        return dto;
    }

    @Override
    public int confirmColumns(String datasetCode, Long actingTenantId, String tableName) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int n = commandRepository.confirmColumns(dataset.getCode(), dataset.getTenantId(), tableName);
        log.info("确认列: dataset={} table={} 行数={}", dataset.getCode(),
                StringUtils.defaultIfBlank(tableName, "(全部)"), n);
        return n;
    }

    @Override
    public int confirmMetrics(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int n = commandRepository.confirmMetrics(dataset.getCode(), dataset.getTenantId());
        log.info("确认指标: dataset={} 行数={}", dataset.getCode(), n);
        return n;
    }

    @Override
    public int confirmRelations(String datasetCode, Long actingTenantId) {
        DatasetEntity dataset = datasetGuard.require(datasetCode, actingTenantId);
        int n = commandRepository.confirmRelations(dataset.getCode(), dataset.getTenantId());
        log.info("确认关系: dataset={} 行数={}", dataset.getCode(), n);
        return n;
    }

    // 聚合 → DTO

    private MetaSnapshotDTO toDTO(String datasetCode, SemanticModelAggregate model) {
        List<MetaSnapshotDTO.Table> tables = new ArrayList<>();
        if (model != null) {
            for (MetaTableEntity table : model.getTables()) {
                tables.add(toTableDTO(table));
            }
        }
        List<MetaSnapshotDTO.Metric> metrics = new ArrayList<>();
        if (model != null) {
            for (MetaMetricEntity metric : model.getMetrics()) {
                metrics.add(toMetricDTO(metric));
            }
        }
        List<MetaSnapshotDTO.Relation> relations = new ArrayList<>();
        if (model != null) {
            for (MetaRelationEntity relation : model.getRelations()) {
                relations.add(toRelationDTO(relation));
            }
        }
        return MetaSnapshotDTO.builder()
                .tables(tables)
                .metrics(metrics)
                .relations(relations)
                .build();
    }

    private MetaSnapshotDTO.Table toTableDTO(MetaTableEntity table) {
        List<MetaSnapshotDTO.Column> columns = new ArrayList<>();
        for (MetaColumnEntity column : table.getColumns()) {
            columns.add(toColumnDTO(column));
        }
        return MetaSnapshotDTO.Table.builder()
                .name(table.getName())
                .bizName(table.getBizName())
                .description(table.getDescription())
                .aliases(orEmpty(table.getAliases()))
                .ord(table.getOrd())
                .grain(table.getGrain())
                .queryable(table.getQueryable())
                .sensitive(table.getSensitive())
                .reviewStatus(reviewCode(table.getReviewStatus()))
                .columns(columns)
                .build();
    }

    private MetaSnapshotDTO.Column toColumnDTO(MetaColumnEntity column) {
        return MetaSnapshotDTO.Column.builder()
                .tableName(column.getTableName())
                .name(column.getName())
                .bizName(column.getBizName())
                .dataType(column.getDataType())
                .role(column.getRole() == null ? null : column.getRole().getCode())
                .description(column.getDescription())
                .aliases(orEmpty(column.getAliases()))
                .options(column.getOptions())
                .ord(column.getOrd())
                .queryable(column.getQueryable())
                .unit(column.getUnit())
                .nullable(column.getNullable())
                .sampleValues(column.getSampleValues())
                .sensitive(column.getSensitive())
                .reviewStatus(reviewCode(column.getReviewStatus()))
                .build();
    }

    private MetaSnapshotDTO.Metric toMetricDTO(MetaMetricEntity metric) {
        MetricCaliberVO caliber = metric.getCaliber() == null
                ? MetricCaliberVO.empty() : metric.getCaliber();
        return MetaSnapshotDTO.Metric.builder()
                .code(metric.getCode())
                .bizName(metric.getBizName())
                .expr(metric.getExpr())
                .requires(orEmpty(metric.getRequires()))
                // 口径两字段从 VO 里展平出来：前端把它们当独立输入框
                .caliberDesc(caliber.getCaliberDesc())
                .baseFilter(caliber.getBaseFilter())
                .unit(metric.getUnit())
                .description(metric.getDescription())
                .aliases(orEmpty(metric.getAliases()))
                .defaultTimeCol(metric.getDefaultTimeCol())
                .priority(metric.getPriority())
                .reviewStatus(reviewCode(metric.getReviewStatus()))
                .build();
    }

    private MetaSnapshotDTO.Relation toRelationDTO(MetaRelationEntity relation) {
        return MetaSnapshotDTO.Relation.builder()
                .leftTable(relation.getLeftTable())
                .leftColumn(relation.getLeftColumn())
                .rightTable(relation.getRightTable())
                .rightColumn(relation.getRightColumn())
                // relType → type：前端字段名就这两个字母的差别， 照搬 relType 会让 PUT 时读到 null（基数丢了）
                .type(relation.getRelType() == null ? null : relation.getRelType().getCode())
                .description(relation.getDescription())
                .reviewStatus(reviewCode(relation.getReviewStatus()))
                .build();
    }

    // DTO → 聚合

    private SemanticModelAggregate toAggregate(String datasetCode, MetaSnapshotDTO snapshot) {
        List<MetaTableEntity> tables = new ArrayList<>();
        if (snapshot.getTables() != null) {
            for (MetaSnapshotDTO.Table table : snapshot.getTables()) {
                // 无名表跳过：前端编辑器允许新增空行，提交时带着它意味着"没填完"。
                if (StringUtils.isBlank(table.getName())) {
                    continue;
                }
                tables.add(toTableEntity(table));
            }
        }
        List<MetaMetricEntity> metrics = new ArrayList<>();
        if (snapshot.getMetrics() != null) {
            for (MetaSnapshotDTO.Metric metric : snapshot.getMetrics()) {
                if (StringUtils.isBlank(metric.getCode())) {
                    continue;
                }
                metrics.add(toMetricEntity(metric));
            }
        }
        List<MetaRelationEntity> relations = new ArrayList<>();
        if (snapshot.getRelations() != null) {
            for (MetaSnapshotDTO.Relation relation : snapshot.getRelations()) {
                // 四个端点缺一个就不是合法关系
                if (StringUtils.isAnyBlank(relation.getLeftTable(), relation.getLeftColumn(),
                        relation.getRightTable(), relation.getRightColumn())) {
                    continue;
                }
                relations.add(toRelationEntity(relation));
            }
        }
        return new SemanticModelAggregate(datasetCode, tables, relations, metrics);
    }

    private MetaTableEntity toTableEntity(MetaSnapshotDTO.Table dto) {
        List<MetaColumnEntity> columns = new ArrayList<>();
        if (dto.getColumns() != null) {
            for (MetaSnapshotDTO.Column column : dto.getColumns()) {
                if (StringUtils.isBlank(column.getName())) {
                    continue;
                }
                columns.add(toColumnEntity(dto.getName(), column));
            }
        }
        return MetaTableEntity.builder()
                .name(dto.getName())
                .bizName(StringUtils.defaultIfBlank(dto.getBizName(), dto.getName()))
                .description(dto.getDescription())
                .aliases(orEmpty(dto.getAliases()))
                .ord(dto.getOrd() == null ? 0 : dto.getOrd())
                .grain(dto.getGrain())
                // null 按 true：与库默认值一致。
                .queryable(dto.getQueryable() == null || dto.getQueryable())
                .sensitive(dto.getSensitive() != null && dto.getSensitive())
                .reviewStatus(reviewVO(dto.getReviewStatus()))
                .columns(columns)
                .build();
    }

    private MetaColumnEntity toColumnEntity(String tableName, MetaSnapshotDTO.Column dto) {
        return MetaColumnEntity.builder()
                .tableName(tableName)
                .name(dto.getName())
                .bizName(StringUtils.defaultIfBlank(dto.getBizName(), dto.getName()))
                .dataType(dto.getDataType())
                // 角色为空按 DIM：给 null 会让那列在拼 SQL 时被当成"角色不明"而跳过
                .role(roleVO(dto.getRole()))
                .description(dto.getDescription())
                .aliases(orEmpty(dto.getAliases()))
                .options(dto.getOptions() == null ? Map.of() : new LinkedHashMap<>(dto.getOptions()))
                .ord(dto.getOrd() == null ? 0 : dto.getOrd())
                .queryable(dto.getQueryable() == null || dto.getQueryable())
                .unit(dto.getUnit())
                .nullable(dto.getNullable() != null && dto.getNullable())
                // 样例值是内省的产物，不是人填的：前端带上就存，没带就空
                .sampleValues(orEmpty(dto.getSampleValues()))
                .sensitive(dto.getSensitive() != null && dto.getSensitive())
                .reviewStatus(reviewVO(dto.getReviewStatus()))
                .build();
    }

    private MetaMetricEntity toMetricEntity(MetaSnapshotDTO.Metric dto) {
        return MetaMetricEntity.builder()
                .code(dto.getCode())
                .bizName(StringUtils.defaultIfBlank(dto.getBizName(), dto.getCode()))
                .expr(dto.getExpr())
                .requires(orEmpty(dto.getRequires()))
                // 两个平铺字段装回 VO：领域层只认 MetricCaliberVO
                .caliber(MetricCaliberVO.of(dto.getCaliberDesc(), dto.getBaseFilter()))
                .unit(dto.getUnit())
                .description(dto.getDescription())
                .aliases(orEmpty(dto.getAliases()))
                .defaultTimeCol(dto.getDefaultTimeCol())
                .priority(dto.getPriority() == null ? 0 : dto.getPriority())
                .reviewStatus(reviewVO(dto.getReviewStatus()))
                .build();
    }

    private MetaRelationEntity toRelationEntity(MetaSnapshotDTO.Relation dto) {
        return MetaRelationEntity.builder()
                .leftTable(dto.getLeftTable())
                .leftColumn(dto.getLeftColumn())
                .rightTable(dto.getRightTable())
                .rightColumn(dto.getRightColumn())
                // 基数为空按多对一：最常见的连接（明细 → 主数据）。
                .relType(relVO(dto.getType()))
                .description(dto.getDescription())
                .reviewStatus(reviewVO(dto.getReviewStatus()))
                .build();
    }

    // 小工具

    private List<String> orEmpty(List<String> values) {
        return values == null ? List.of() : values;
    }

    private String reviewCode(ReviewStatusEnumVO status) {
        return status == null ? null : status.getCode();
    }

    /** 字符串 → 确认状态。 */
    private ReviewStatusEnumVO reviewVO(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        for (ReviewStatusEnumVO value : ReviewStatusEnumVO.values()) {
            if (value.getCode().equalsIgnoreCase(code)) {
                return value;
            }
        }
        log.warn("未知的确认状态，按默认处理: {}", code);
        return null;
    }

    private ColumnRoleEnumVO roleVO(String code) {
        if (StringUtils.isBlank(code)) {
            return ColumnRoleEnumVO.DIM;
        }
        for (ColumnRoleEnumVO value : ColumnRoleEnumVO.values()) {
            if (value.getCode().equalsIgnoreCase(code)) {
                return value;
            }
        }
        // 角色认不出时退回 DIM 并 warn：DIM 是最保守的可用值（能筛不能算）， 而给 MEASURE 会让一个拼错的字符串变成一个错误的口径
        log.warn("未知的列角色，按 DIM 处理: {}", code);
        return ColumnRoleEnumVO.DIM;
    }

    private RelationTypeEnumVO relVO(String code) {
        if (StringUtils.isBlank(code)) {
            return RelationTypeEnumVO.MANY_TO_ONE;
        }
        for (RelationTypeEnumVO value : RelationTypeEnumVO.values()) {
            if (value.getCode().equalsIgnoreCase(code)) {
                return value;
            }
        }
        log.warn("未知的关系基数，按 MANY_TO_ONE 处理: {}", code);
        return RelationTypeEnumVO.MANY_TO_ONE;
    }
}
