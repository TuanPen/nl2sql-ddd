package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.infrastructure.dao.IMetaDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaColumnPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaMetricPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaRelationPO;
import vip.changpeng.nl2sql.infrastructure.dao.po.MetaTablePO;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 语义模型仓储实现：四次查询拼装成聚合。 */
@Slf4j
@Repository
public class MetaRepository implements IMetaRepository {

    /** text[] 在 SQL 里以 '|' 拼接，这里按同样分隔符拆回 */
    private static final String ARRAY_DELIMITER = "\\|";

    @Resource
    private IMetaDao metaDao;

    @Resource
    private ObjectMapper objectMapper;

    @Override
    public SemanticModelAggregate load(String datasetCode, Long tenantId) {
        Map<String, MetaTableEntity> tableIndex = new LinkedHashMap<>();
        metaDao.selectTables(datasetCode, tenantId).stream()
                .sorted(Comparator.comparing(po -> po.getOrd() == null ? 0 : po.getOrd()))
                .forEach(po -> {
                    MetaTableEntity table = toTable(po);
                    tableIndex.put(table.getName(), table);
                });

        for (MetaColumnPO po : metaDao.selectColumns(datasetCode, tenantId)) {
            MetaTableEntity table = tableIndex.get(po.getTableName());
            if (table == null) {
                log.warn("列 {}.{} 找不到所属表，已跳过", po.getTableName(), po.getName());
                continue;
            }
            table.addColumn(toColumn(po));
        }

        List<MetaMetricEntity> metrics = metaDao.selectMetrics(datasetCode, tenantId).stream()
                .map(this::toMetric)
                .toList();

        List<MetaRelationEntity> relations = metaDao.selectRelations(datasetCode, tenantId).stream()
                .map(this::toRelation)
                .toList();

        return new SemanticModelAggregate(datasetCode, new ArrayList<>(tableIndex.values()),
                relations, metrics);
    }

    @Override
    public boolean indexStale(String datasetCode, Long tenantId) {
        // 比较在库里做：两边各是几十万行时会话端拉两遍时间戳不划算，而 SQL 只需两个 max
        return Boolean.TRUE.equals(metaDao.selectIndexStale(datasetCode, tenantId));
    }

    @Override
    public String semanticDigest(String datasetCode, Long tenantId) {
        String digest = metaDao.selectSemanticDigest(datasetCode, tenantId);
        if (StringUtils.isBlank(digest)) {
            // 空摘要会让所有数据集共用同一个缓存 key；宁可用一个固定值（等于不缓存）也不返回空
            log.warn("语义层指纹为空，计划缓存将退化为按数据集隔离: dataset={}", datasetCode);
            return "no-digest";
        }
        return digest;
    }

    private MetaTableEntity toTable(MetaTablePO po) {
        return MetaTableEntity.builder()
                .name(po.getName())
                .bizName(po.getBizName())
                .description(po.getDescription())
                .aliases(splitArray(po.getAliases()))
                .ord(po.getOrd())
                .grain(po.getGrain())
                .queryable(po.getQueryable())
                .sensitive(po.getSensitive())
                .reviewStatus(ReviewStatusEnumVO.fromReviewed(Boolean.TRUE.equals(po.getReviewed())))
                .build();
    }

    private MetaColumnEntity toColumn(MetaColumnPO po) {
        return MetaColumnEntity.builder()
                .tableName(po.getTableName())
                .name(po.getName())
                .bizName(po.getBizName())
                .dataType(po.getDataType())
                .role(ColumnRoleEnumVO.getByCode(po.getRole()))
                .description(po.getDescription())
                .aliases(splitArray(po.getAliases()))
                .options(parseOptions(po.getOptions()))
                .ord(po.getOrd())
                .queryable(po.getQueryable())
                .unit(po.getUnit())
                .nullable(po.getNullable())
                .sampleValues(parseSampleValues(po.getSampleValues()))
                .sensitive(po.getSensitive())
                .reviewStatus(ReviewStatusEnumVO.fromReviewed(Boolean.TRUE.equals(po.getReviewed())))
                .build();
    }

    private MetaMetricEntity toMetric(MetaMetricPO po) {
        return MetaMetricEntity.builder()
                .code(po.getCode())
                .bizName(po.getBizName())
                .expr(po.getExpr())
                .requires(splitArray(po.getRequires()))
                .caliber(MetricCaliberVO.of(po.getCaliberDesc(), po.getBaseFilter()))
                .unit(po.getUnit())
                .description(po.getDescription())
                .aliases(splitArray(po.getAliases()))
                .defaultTimeCol(po.getDefaultTimeCol())
                .priority(po.getPriority())
                .reviewStatus(ReviewStatusEnumVO.fromReviewed(Boolean.TRUE.equals(po.getReviewed())))
                .build();
    }

    private MetaRelationEntity toRelation(MetaRelationPO po) {
        return MetaRelationEntity.builder()
                .leftTable(po.getLeftTable())
                .leftColumn(po.getLeftColumn())
                .rightTable(po.getRightTable())
                .rightColumn(po.getRightColumn())
                .relType(RelationTypeEnumVO.getByCode(po.getRelType()))
                .description(po.getDescription())
                .reviewStatus(ReviewStatusEnumVO.fromReviewed(Boolean.TRUE.equals(po.getReviewed())))
                .build();
    }

    private List<String> splitArray(String raw) {
        if (StringUtils.isBlank(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split(ARRAY_DELIMITER))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .toList();
    }

    private Map<String, String> parseOptions(String json) {
        if (StringUtils.isBlank(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (Exception e) {
            log.warn("列枚举字典解析失败，按空处理：{}", json, e);
            return Map.of();
        }
    }

    /** 样例值在库里有 两种形状 ，只认一种会静默丢数据： ["待付款","已付款"] —— 本工程内省采样写进去的（SELECT DISTINCT ... */
    private List<String> parseSampleValues(String json) {
        if (StringUtils.isBlank(json)) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node.isArray()) {
                return objectMapper.convertValue(node, new TypeReference<List<String>>() {
                });
            }
            if (node.isObject()) {
                List<String> values = new ArrayList<>();
                node.fieldNames().forEachRemaining(values::add);
                return values;
            }
            log.warn("列样例值形状不认识，按空处理：{}", json);
        } catch (Exception e) {
            log.warn("列样例值解析失败，按空处理：{}", json, e);
        }
        return List.of();
    }
}
