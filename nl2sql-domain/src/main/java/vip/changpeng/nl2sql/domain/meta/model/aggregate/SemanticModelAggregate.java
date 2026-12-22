package vip.changpeng.nl2sql.domain.meta.model.aggregate;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMatchVO;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** 语义模型聚合根：一个数据集的全部表、列、指标、关系。 */
@Getter
public class SemanticModelAggregate {

    /** 数据集编码，聚合的身份标识 */
    private final String datasetCode;

    private final List<MetaTableEntity> tables;

    private final List<MetaRelationEntity> relations;

    private final List<MetaMetricEntity> metrics;

    public SemanticModelAggregate(String datasetCode,
                                  List<MetaTableEntity> tables,
                                  List<MetaRelationEntity> relations,
                                  List<MetaMetricEntity> metrics) {
        if (StringUtils.isBlank(datasetCode)) {
            throw new IllegalArgumentException("语义模型必须绑定 datasetCode");
        }
        this.datasetCode = datasetCode;
        this.tables = tables == null ? List.of() : List.copyOf(tables);
        this.relations = relations == null ? List.of() : List.copyOf(relations);
        this.metrics = metrics == null ? List.of() : List.copyOf(metrics);
    }

    public boolean isEmpty() {
        return tables.isEmpty();
    }

    /** 按表名查找（忽略大小写）。 */
    public Optional<MetaTableEntity> findTable(String tableName) {
        if (StringUtils.isBlank(tableName)) {
            return Optional.empty();
        }
        return tables.stream()
                .filter(table -> tableName.equalsIgnoreCase(table.getName()))
                .findFirst();
    }

    /** 按「表名.列名」查找列。 */
    public Optional<MetaColumnEntity> findColumn(String qualifiedName) {
        if (StringUtils.isBlank(qualifiedName)) {
            return Optional.empty();
        }
        int dot = qualifiedName.lastIndexOf('.');
        if (dot <= 0 || dot == qualifiedName.length() - 1) {
            return Optional.empty();
        }
        String tablePart = qualifiedName.substring(0, dot);
        String columnPart = qualifiedName.substring(dot + 1);

        Optional<MetaColumnEntity> exact = findColumn(tablePart, columnPart);
        if (exact.isPresent()) {
            return exact;
        }

        String suffix = "." + tablePart.toLowerCase(Locale.ROOT);
        List<MetaColumnEntity> suffixHits = tables.stream()
                .filter(table -> table.getName() != null
                        && table.getName().toLowerCase(Locale.ROOT).endsWith(suffix))
                .map(table -> table.findColumn(columnPart))
                .flatMap(Optional::stream)
                .toList();
        return suffixHits.size() == 1 ? Optional.of(suffixHits.get(0)) : Optional.empty();
    }

    /** 按表名 + 列名查找列。 */
    public Optional<MetaColumnEntity> findColumn(String tableName, String columnName) {
        return findTable(tableName).flatMap(table -> table.findColumn(columnName));
    }

    public Optional<MetaMetricEntity> findMetric(String code) {
        if (StringUtils.isBlank(code)) {
            return Optional.empty();
        }
        return metrics.stream()
                .filter(metric -> code.equals(metric.getCode()))
                .findFirst();
    }

    /** 可被检索的表：整表不敏感且允许对外提问。 */
    public List<MetaTableEntity> retrievableTables() {
        return tables.stream()
                .filter(table -> !table.isSensitive() && table.isQueryable())
                .toList();
    }

    /** 可进 prompt 的列（跨表）。 */
    public List<MetaColumnEntity> promptVisibleColumns() {
        return retrievableTables().stream()
                .flatMap(table -> table.promptVisibleColumns().stream())
                .toList();
    }

    /** 指标依赖的表集合。 */
    public Set<String> tablesRequiredBy(List<String> metricCodes) {
        if (metricCodes == null || metricCodes.isEmpty()) {
            return Set.of();
        }
        return metrics.stream()
                .filter(metric -> metricCodes.contains(metric.getCode()))
                .flatMap(metric -> metric.getRequires() == null
                        ? java.util.stream.Stream.<String>empty()
                        : metric.getRequires().stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 与指定表直接相连的表名集合，供 JOIN 路径推导的起点。 */
    public Set<String> neighborsOf(String tableName) {
        if (StringUtils.isBlank(tableName)) {
            return Set.of();
        }
        return relations.stream()
                .map(relation -> relation.otherSide(tableName))
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 按用户词解析指标。 */
    public MetricMatchVO resolveMetricByTerm(String term) {
        List<MetaMetricEntity> hits = metrics.stream()
                .filter(metric -> metric.matchesTerm(term))
                .toList();

        if (hits.isEmpty()) {
            return MetricMatchVO.none();
        }
        if (hits.size() == 1) {
            return MetricMatchVO.exact(hits.get(0));
        }

        int topPriority = hits.stream()
                .mapToInt(MetaMetricEntity::priorityOrZero)
                .max()
                .orElse(0);

        List<MetaMetricEntity> topHits = hits.stream()
                .filter(metric -> metric.priorityOrZero() == topPriority)
                .toList();

        return topHits.size() == 1
                ? MetricMatchVO.exact(topHits.get(0))
                : MetricMatchVO.ambiguous(topHits);
    }
}
