package vip.changpeng.nl2sql.domain.meta.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaSummaryVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoItemVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoViewVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaTodoService;

import java.util.ArrayList;
import java.util.List;

/** 语义层体检实现。 */
@Service
public class MetaTodoServiceImpl implements IMetaTodoService {

    @Override
    public MetaTodoViewVO build(SemanticModelAggregate model, boolean indexStale) {
        List<MetaTableEntity> tables = model == null ? List.of() : nullSafe(model.getTables());
        List<MetaMetricEntity> metrics = model == null ? List.of() : nullSafe(model.getMetrics());
        List<MetaRelationEntity> relations = model == null ? List.of() : nullSafe(model.getRelations());

        List<MetaColumnEntity> allColumns = new ArrayList<>();
        for (MetaTableEntity table : tables) {
            if (table.getColumns() != null) {
                allColumns.addAll(table.getColumns());
            }
        }

        Buckets b = collect(tables, allColumns, metrics, relations);
        List<MetaTodoItemVO> blockers = blockers(b, metrics.size(), relations.size(), indexStale);
        List<MetaTodoItemVO> items = items(b);

        MetaSummaryVO summary = MetaSummaryVO.builder()
                .tables(tables.size())
                .columns(allColumns.size())
                .businessColumns(allColumns.size() - b.notQueryable.size())
                .relations(relations.size())
                .metrics(metrics.size())
                .metricsWithoutFilter(b.metricNoFilter.size())
                .columnsMissingBizName(b.noBizName.size())
                .enumWithoutDict(b.enumNoDict.size())
                .pendingReview(b.pendingColumns.size() + b.pendingTables.size()
                        + b.pendingMetrics.size() + b.pendingRels.size())
                .notQueryable(b.notQueryable.size())
                .build();

        return MetaTodoViewVO.builder()
                .dataset(model == null ? null : model.getDatasetCode())
                .blockers(blockers)
                .items(items)
                .summary(summary)
                .indexStale(indexStale)
                .build();
    }

    // 收集

    /** 各类待办的具体对象，边扫边装 */
    private static final class Buckets {

        private final List<String> noBizName = new ArrayList<>();

        private final List<String> enumNoDict = new ArrayList<>();

        private final List<String> notQueryable = new ArrayList<>();

        private final List<String> pendingColumns = new ArrayList<>();

        private final List<String> pendingTables = new ArrayList<>();

        private final List<String> pendingMetrics = new ArrayList<>();

        private final List<String> pendingRels = new ArrayList<>();

        private final List<String> metricNoFilter = new ArrayList<>();
    }

    private Buckets collect(List<MetaTableEntity> tables, List<MetaColumnEntity> allColumns,
                            List<MetaMetricEntity> metrics, List<MetaRelationEntity> relations) {
        Buckets b = new Buckets();
        for (MetaTableEntity table : tables) {
            if (!confirmed(table.getReviewStatus())) {
                b.pendingTables.add(table.getName());
            }
        }
        for (MetaColumnEntity column : allColumns) {
            String key = column.getTableName() + "." + column.getName();
            if (Boolean.FALSE.equals(column.getQueryable())) {
                // 技术字段不计入"缺业务名"：它们本来就不进 prompt， 算进来会让上百条审计列永远挂在清单上，把真正要改的那几条淹掉
                b.notQueryable.add(key);
                continue;
            }
            if (StringUtils.isBlank(column.getBizName())) {
                b.noBizName.add(key);
            }
            if (column.getRole() == ColumnRoleEnumVO.ENUM
                    && (column.getOptions() == null || column.getOptions().isEmpty())) {
                b.enumNoDict.add(key);
            }
            if (!confirmed(column.getReviewStatus())) {
                b.pendingColumns.add(key);
            }
        }
        for (MetaMetricEntity metric : metrics) {
            if (metric.getCaliber() == null || !metric.getCaliber().hasSqlFragment()) {
                b.metricNoFilter.add(metric.getCode());
            }
            if (!confirmed(metric.getReviewStatus())) {
                b.pendingMetrics.add(metric.getCode());
            }
        }
        for (MetaRelationEntity relation : relations) {
            if (!confirmed(relation.getReviewStatus())) {
                b.pendingRels.add(relation.getLeftTable() + "." + relation.getLeftColumn()
                        + ">" + relation.getRightTable() + "." + relation.getRightColumn());
            }
        }
        return b;
    }

    /** null 视为未确认：宁可多提醒一次，也不要把"没标过"当成"已经确认过" */
    private boolean confirmed(ReviewStatusEnumVO status) {
        return status == ReviewStatusEnumVO.CONFIRMED;
    }

    // 阻断项

    private List<MetaTodoItemVO> blockers(Buckets b, int metricCount, int relationCount,
                                          boolean indexStale) {
        List<MetaTodoItemVO> out = new ArrayList<>();
        if (metricCount == 0) {
            out.add(item("noMetric", "指标数为 0",
                    "此刻系统对任何业务问题都回「指标不存在」——这不是「缺一块」，是整条链路不可用",
                    0, List.of(), null, true));
        }
        if (relationCount == 0) {
            out.add(item("noRelation", "没有任何表关系",
                    "跨表问题（哪个客户订单最高、物料库存还剩多少）全部答不了，只剩单表计数可问",
                    0, List.of(), null, true));
        }
        if (indexStale) {
            out.add(item("indexStale", "向量索引落后于元数据",
                    "召回到的仍是旧措辞，症状是「改了口径但问答没变」；点一次重建向量索引即可",
                    0, List.of(), null, true));
        }
        return out;
    }

    // 建议项

    private List<MetaTodoItemVO> items(Buckets b) {
        List<MetaTodoItemVO> out = new ArrayList<>();
        addIfAny(out, "noBizName", "缺业务名", b.noBizName, "columns",
                "业务名进 prompt；缺了模型只能看到物理列名，中文问法匹配不上");
        addIfAny(out, "enumNoDict", "枚举列缺字典", b.enumNoDict, "columns",
                "中文取值翻译不回库里编码，筛选会查不到数据（且不报错）");
        addIfAny(out, "metricNoFilter", "指标缺口径", b.metricNoFilter, "metricNoFilter",
                "空口径等于全表都算：退款单、作废单会被一起统计，而结果看起来完全正常。"
                        + "这一项不代劳，必须人定");
        addIfAny(out, "pendingColumn", "待确认的列", b.pendingColumns, "pending",
                "由注释/规则/外键生成的草稿，人看过才算数");
        // 待确认拆成两条：合成一条会让"待办显示 N、点进去只有 M 列"——剩下的表/指标/关系 在列列表里根本不存在，用户会以为数据丢了
        List<String> pendingOther = new ArrayList<>();
        pendingOther.addAll(b.pendingTables);
        pendingOther.addAll(b.pendingMetrics);
        pendingOther.addAll(b.pendingRels);
        addIfAny(out, "pendingOther", "待确认的表/指标/关系", pendingOther, null,
                "这些不在列列表里，到对应页签逐个看（表属性、指标口径、关系基数）");
        addIfAny(out, "notQueryable", "技术字段（不进 prompt）", b.notQueryable, "notQueryable",
                "审计/技术字段默认不参与召回与问答；某个库拿它当业务时间时可以在这里放出来");
        return out;
    }

    private void addIfAny(List<MetaTodoItemVO> out, String key, String label, List<String> keys,
                          String filter, String detail) {
        if (keys.isEmpty()) {
            return;
        }
        out.add(item(key, label, detail, keys.size(), keys, filter, false));
    }

    private MetaTodoItemVO item(String key, String label, String detail, int count,
                                List<String> keys, String filter, boolean blocker) {
        return MetaTodoItemVO.builder()
                .key(key)
                .label(label)
                .detail(detail)
                .count(count)
                .keys(keys == null ? List.of() : List.copyOf(keys))
                .filter(filter)
                .blocker(blocker)
                .build();
    }

    private <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
