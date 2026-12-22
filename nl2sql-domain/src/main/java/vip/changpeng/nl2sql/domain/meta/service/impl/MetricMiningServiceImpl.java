package vip.changpeng.nl2sql.domain.meta.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.adapter.port.IAggExtractPort;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftConfidenceEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftDiagnosisVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMiningResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MiningSampleVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetricMiningService;
import vip.changpeng.nl2sql.types.common.MetaExprNormalizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 指标挖掘实现：聚类键是 单个聚合表达式 ，两个通道用不同分母计数。 */
@Service
public class MetricMiningServiceImpl implements IMetricMiningService {

    private static final Logger log = LoggerFactory.getLogger(MetricMiningServiceImpl.class);

    /** 默认窗口：30 天。 */
    public static final int DEFAULT_DAYS = 30;

    /** 通道 B 的门槛：2 次独立重写。 */
    static final int MIN_FREEFORM_HITS = 2;

    /** 通道 A 的门槛：3 个不同问句。 */
    static final int MIN_IR_QUESTIONS = 3;

    /** 一次最多回多少条：待办清单超过 20 条就没人看了 */
    private static final int MAX_DRAFTS = 20;

    /** 每条草稿最多附三条样本问句 */
    private static final int MAX_QUESTIONS = 3;

    /** 通道 B 的编码；其余（含加 channel 列之前的 NULL）一律按 A 处理 */
    private static final String CHANNEL_FREEFORM = "freeform";

    private final IAggExtractPort aggExtractPort;

    public MetricMiningServiceImpl(IAggExtractPort aggExtractPort) {
        this.aggExtractPort = aggExtractPort;
    }

    @Override
    public MetricMiningResultVO mine(List<MiningSampleVO> samples, SemanticModelAggregate model, int windowDays) {
        List<MiningSampleVO> safe = samples == null ? List.of() : samples;
        // 同一条 SQL 只解析一次：解析要跑 Calcite，而重复问句产出的 SQL 往往逐字相同
        Map<String, Optional<AggSampleVO>> parsedCache = new HashMap<>();
        List<AggSampleVO> parsed = new ArrayList<>();
        for (MiningSampleVO sample : safe) {
            String sql = sample.getSqlText();
            if (StringUtils.isBlank(sql) || !looksAggregate(sql)) {
                continue;
            }
            Optional<AggSampleVO> one = parsedCache.computeIfAbsent(sql,
                    key -> Optional.ofNullable(aggExtractPort.extract(key)));
            if (one.isEmpty()) {
                continue;
            }
            // 解析结果按 SQL 缓存，但问句与通道是每一行自己的，不能共用
            parsed.add(AggSampleVO.builder()
                    .question(sample.getQuestion())
                    .channel(sample.getChannel())
                    .aggregations(one.get().getAggregations())
                    .groupByColumns(one.get().getGroupByColumns())
                    .tables(one.get().getTables())
                    .filterColumns(one.get().getFilterColumns())
                    .build());
        }
        MetricMiningResultVO result = cluster(parsed, model, windowDays);
        // 扫描到的原始行数回填进诊断：cluster 只看到"解析成功"的那部分，看不到池子有多小
        MetricDraftDiagnosisVO diagnosis = result.getDiagnosis();
        diagnosis.setScannedLogs(safe.size());
        log.debug("指标挖掘: 样本 {} 条, 解析成功 {} 条, 候选 {} 组, 输出 {} 条",
                safe.size(), parsed.size(), diagnosis.getCandidateGroups(), diagnosis.getKept());
        return rebuildWith(result.getDrafts(), diagnosis);
    }

    @Override
    public MetricMiningResultVO cluster(List<AggSampleVO> parsed, SemanticModelAggregate model, int windowDays) {
        List<AggSampleVO> safe = parsed == null ? List.of()
                : parsed.stream().filter(java.util.Objects::nonNull).toList();

        Map<String, DraftBucket> buckets = new LinkedHashMap<>();
        for (AggSampleVO sample : safe) {
            for (String agg : sample.getAggregations()) {
                String key = MetaExprNormalizer.normalize(agg);
                if (key.isEmpty()) {
                    continue;
                }
                buckets.computeIfAbsent(key, k -> new DraftBucket(agg, sample)).add(sample);
            }
        }

        Set<String> existingExprs = existingExpressions(model);
        Set<String> existingCodes = existingCodes(model);

        int belowThreshold = 0;
        int alreadyExists = 0;
        List<DraftBucket> kept = new ArrayList<>();
        for (Map.Entry<String, DraftBucket> entry : buckets.entrySet()) {
            DraftBucket bucket = entry.getValue();
            // 已有同表达式的指标就不再建议：代码里确认过的口径比日志推出来的更可信
            if (existingExprs.contains(entry.getKey())) {
                alreadyExists++;
                continue;
            }
            if (!bucket.reachesThreshold()) {
                belowThreshold++;
                continue;
            }
            kept.add(bucket);
        }
        // 排序以综合分数为主，同分时通道 B 次数多的在前：两条证据等量时， "有人真的手写过"比"同一句问句被重放"更值得先看
        kept.sort(Comparator.comparingInt(DraftBucket::score).reversed()
                .thenComparing(Comparator.comparingInt(DraftBucket::getFreeformHits).reversed())
                .thenComparing(bucket -> bucket.rawExpr));

        List<MetricDraftVO> drafts = new ArrayList<>();
        for (DraftBucket bucket : kept.subList(0, Math.min(kept.size(), MAX_DRAFTS))) {
            drafts.add(bucket.toDraft(model, existingCodes));
        }

        // 这里看到的是"已解析成功的样本"，所以暂且把它同时当作扫描数； mine 会用原始行数覆盖 scannedLogs，两个数的差别正是"有多少条解析不了"
        MetricDraftDiagnosisVO diagnosis = diagnose(windowDays, safe.size(), safe.size(),
                buckets.size(), belowThreshold, alreadyExists, drafts.size());
        return rebuildWith(drafts, diagnosis);
    }

    // 诊断

    /** 诊断文案按流水线顺序判，第一个成立的解释就是断点。 */
    private MetricDraftDiagnosisVO diagnose(int windowDays, int scannedLogs, int aggregatedSqls,
                                            int candidateGroups, int belowThreshold, int alreadyExists,
                                            int keptCount) {
        MetricDraftDiagnosisVO.MetricDraftDiagnosisVOBuilder builder = MetricDraftDiagnosisVO.builder()
                .windowDays(windowDays)
                .scannedLogs(scannedLogs)
                .aggregatedSqls(aggregatedSqls)
                .candidateGroups(candidateGroups)
                .belowThreshold(belowThreshold)
                .alreadyExists(alreadyExists)
                .kept(keptCount);

        if (candidateGroups == 0 && aggregatedSqls == 0) {
            return builder
                    .conclusion("近 " + windowDays + " 天没有可挖掘的问答日志")
                    .nextAction("先正常使用这个数据集问一段时间；挖掘只统计成功且返回了非空行的问答")
                    .build();
        }
        if (candidateGroups == 0) {
            return builder
                    .conclusion("扫到的日志里没有聚合表达式")
                    .nextAction("挖掘只认 SUM/COUNT/AVG/MIN/MAX；明细查询与列表类问答不产生指标候选")
                    .build();
        }
        if (keptCount > 0) {
            return builder
                    .conclusion("共 " + candidateGroups + " 组候选，输出 " + keptCount + " 条"
                            + detailOf(belowThreshold, alreadyExists))
                    .nextAction("逐条确认业务名与口径后再采纳；草稿本身不影响任何已有问答")
                    .build();
        }
        if (alreadyExists > 0 && belowThreshold == 0) {
            return builder
                    .conclusion(candidateGroups + " 组候选全部已是现有指标")
                    .nextAction("不用做什么：这些聚合已经在语义层里了")
                    .build();
        }
        return builder
                .conclusion("有 " + candidateGroups + " 组候选，都没达到门槛"
                        + detailOf(belowThreshold, alreadyExists))
                .nextAction("继续积累使用；或把确实高频的聚合直接手工建成指标")
                .build();
    }

    private String detailOf(int belowThreshold, int alreadyExists) {
        if (belowThreshold == 0 && alreadyExists == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder("；其中 ");
        if (belowThreshold > 0) {
            sb.append(belowThreshold).append(" 组次数不够");
        }
        if (belowThreshold > 0 && alreadyExists > 0) {
            sb.append("、");
        }
        if (alreadyExists > 0) {
            sb.append(alreadyExists).append(" 组已存在");
        }
        return sb.toString();
    }

    // helpers

    private MetricMiningResultVO rebuildWith(List<MetricDraftVO> drafts, MetricDraftDiagnosisVO diagnosis) {
        return MetricMiningResultVO.builder()
                .drafts(drafts == null ? List.of() : drafts)
                .diagnosis(diagnosis)
                .build();
    }

    /** 只认"括号前是聚合函数名"的写法。 */
    private boolean looksAggregate(String sql) {
        String s = sql.toLowerCase(Locale.ROOT);
        return s.contains("sum(") || s.contains("count(") || s.contains("avg(")
                || s.contains("min(") || s.contains("max(");
    }

    /** 归一化见 MetaExprNormalizer：括号内的空白也必须去掉，否则同一表达式会被拆成两条 */

    /** 已有指标表达式的归一化集合。 */
    private Set<String> existingExpressions(SemanticModelAggregate model) {
        Set<String> out = new LinkedHashSet<>();
        if (model == null || model.getMetrics() == null) {
            return out;
        }
        for (MetaMetricEntity metric : model.getMetrics()) {
            String expr = metric.getExpr();
            if (StringUtils.isNotBlank(expr)) {
                out.add(MetaExprNormalizer.normalize(expr));
            }
        }
        return out;
    }

    private Set<String> existingCodes(SemanticModelAggregate model) {
        Set<String> out = new LinkedHashSet<>();
        if (model == null || model.getMetrics() == null) {
            return out;
        }
        for (MetaMetricEntity metric : model.getMetrics()) {
            if (StringUtils.isNotBlank(metric.getCode())) {
                out.add(metric.getCode());
            }
        }
        return out;
    }

    /** 一组"同一个聚合"的样本。 */
    private class DraftBucket {

        /** 首次出现的原文，采纳时原样写入 */
        private final String rawExpr;

        /** 首次出现的样本，用来取表名与列集合 */
        private final AggSampleVO first;

        /** 通道 B 的行数 */
        private int freeformHits;

        /** 通道 A 的不同问句 */
        private final Set<String> irQuestions = new LinkedHashSet<>();

        /** 全部样本问句，最多留三条 */
        private final Set<String> questions = new LinkedHashSet<>();

        private final Set<String> groupBy = new LinkedHashSet<>();

        private final Set<String> filterColumns = new LinkedHashSet<>();

        private final Set<String> tables = new LinkedHashSet<>();

        DraftBucket(String rawExpr, AggSampleVO first) {
            this.rawExpr = rawExpr;
            this.first = first;
        }

        int getFreeformHits() {
            return freeformHits;
        }

        void add(AggSampleVO sample) {
            if (CHANNEL_FREEFORM.equalsIgnoreCase(StringUtils.trimToEmpty(sample.getChannel()))) {
                freeformHits++;
            } else if (StringUtils.isNotBlank(sample.getQuestion())) {
                irQuestions.add(sample.getQuestion().trim());
            }
            if (questions.size() < MAX_QUESTIONS && StringUtils.isNotBlank(sample.getQuestion())) {
                questions.add(sample.getQuestion().trim());
            }
            groupBy.addAll(sample.getGroupByColumns());
            filterColumns.addAll(sample.getFilterColumns());
            tables.addAll(sample.getTables());
        }

        int score() {
            return freeformHits + irQuestions.size();
        }

        /** 门槛按通道分别判，不是把分数加总后比一个数。 */
        boolean reachesThreshold() {
            return freeformHits >= MIN_FREEFORM_HITS || irQuestions.size() >= MIN_IR_QUESTIONS;
        }

        MetricDraftVO toDraft(SemanticModelAggregate model, Set<String> existingCodes) {
            String table = tableOf(rawExpr, first);
            String column = columnOf(rawExpr);
            String function = functionOf(rawExpr);
            String code = codeOf(function, table, column, existingCodes);
            List<String> requires = tables.isEmpty() ? List.of(table) : new ArrayList<>(tables);
            return MetricDraftVO.builder()
                    .code(code)
                    .bizName(bizNameOf(model, table, column, function))
                    .expr(rawExpr)
                    .requires(requires)
                    .groupByColumns(new ArrayList<>(groupBy))
                    .filterColumns(new ArrayList<>(filterColumns))
                    .freeformHits(freeformHits)
                    .irDistinctQuestions(irQuestions.size())
                    .score(score())
                    .sampleQuestions(new ArrayList<>(questions))
                    .note(noteOf())
                    .confidence(freeformHits >= MIN_FREEFORM_HITS
                            ? MetricDraftConfidenceEnumVO.HIGH : MetricDraftConfidenceEnumVO.MEDIUM)
                    .build();
        }

        private String noteOf() {
            if (filterColumns.isEmpty()) {
                return null;
            }
            return "原 SQL 还在 WHERE 里过滤了 " + String.join("、", filterColumns)
                    + "：口径（含时间范围）需要你来定，这里不代劳";
        }
    }

    // 表达式与命名

    /** 聚合函数括号里的内容，已经去掉 DISTINCT 修饰。 */
    private String innerOf(String agg) {
        int open = agg.indexOf('(');
        if (open < 0 || !agg.endsWith(")")) {
            return "";
        }
        String inner = agg.substring(open + 1, agg.length() - 1).trim();
        String upper = inner.toUpperCase(Locale.ROOT);
        return upper.startsWith("DISTINCT ") ? inner.substring("DISTINCT ".length()).trim() : inner;
    }

    /** SUM(orders.qty) → orders；不带表前缀时取查询里的第一张表 */
    private String tableOf(String agg, AggSampleVO sample) {
        String inner = innerOf(agg);
        // 用最后一个点：三段标识符（schema.表.列）的表名是前两段
        int dot = inner.lastIndexOf('.');
        if (dot > 0) {
            return inner.substring(0, dot).trim();
        }
        return sample.getTables().isEmpty() ? "" : sample.getTables().get(0);
    }

    /** SUM(orders.qty) → qty；COUNT(*) → * */
    private String columnOf(String agg) {
        String inner = innerOf(agg);
        if (inner.isEmpty()) {
            return "*";
        }
        if ("*".equals(inner)) {
            return "*";
        }
        int dot = inner.lastIndexOf('.');
        return dot >= 0 ? inner.substring(dot + 1).trim() : inner;
    }

    private String functionOf(String agg) {
        int open = agg.indexOf('(');
        return open > 0 ? agg.substring(0, open).trim().toUpperCase(Locale.ROOT) : "SUM";
    }

    /** 编码用列名不用中文名：它会被 IR、URL、缓存 key 引用，含中文在这些地方都难处理。 */
    private String codeOf(String function, String table, String column, Set<String> existingCodes) {
        String head = "COUNT".equals(function) ? "cnt" : function.toLowerCase(Locale.ROOT);
        String flatTable = table.replace('.', '_');
        String base = "*".equals(column) || StringUtils.isBlank(flatTable)
                ? head + (StringUtils.isBlank(flatTable) ? "_metric" : "_" + flatTable)
                : head + "_" + flatTable + "_" + column;
        String code = base;
        int i = 2;
        while (existingCodes.contains(code)) {
            code = base + "_" + i++;
        }
        return code;
    }

    /** 中文名：列的业务名 + 聚合后缀。 */
    private String bizNameOf(SemanticModelAggregate model, String table, String column, String function) {
        String suffix = switch (function) {
            case "COUNT" -> "数量";
            case "AVG" -> "平均";
            case "MIN" -> "最小值";
            case "MAX" -> "最大值";
            default -> "合计";
        };
        if (model == null || StringUtils.isBlank(table)) {
            return column + suffix;
        }
        if ("*".equals(column)) {
            String tableName = model.findTable(table)
                    .map(t -> StringUtils.isBlank(t.getBizName()) ? t.getName() : t.getBizName())
                    .orElse(table);
            return tableName + "记录数";
        }
        MetaColumnEntity entity = model.findColumn(table, column).orElse(null);
        String base = entity == null || StringUtils.isBlank(entity.getBizName())
                ? column : entity.getBizName();
        return base + suffix;
    }
}
