package vip.changpeng.nl2sql.domain.meta.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricSuggestionVO;
import vip.changpeng.nl2sql.domain.meta.service.IDerivedMetricSuggestionService;
import vip.changpeng.nl2sql.types.common.MetaExprNormalizer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 派生指标建议实现：按"同表同单位可直除"的结构规则找比率指标。 */
@Service
public class DerivedMetricSuggestionServiceImpl implements IDerivedMetricSuggestionService {

    /** 已知的比率组合（分子列, 分母列, 业务名, 口径说明, 是否越高越好）。 */
    private static final List<Pattern> KNOWN_PATTERNS = List.of(
            new Pattern("qualified_qty", "report_qty", "报工合格率", "合格数量占报工数量的比例", true),
            new Pattern("completed_qty", "plan_qty", "工单达成率", "完工入库数量占计划生产数量的比例", true),
            new Pattern("delivered_qty", "order_qty", "订单交付率", "已发货数量占订单数量的比例", true),
            new Pattern("received_qty", "order_qty", "采购到货率", "已收货数量占采购订单数量的比例", true),
            new Pattern("scrap_qty", "completed_qty", "生产报废率", "报废数量占完工数量的比例，越低越好", false)
    );

    /** 分子语义词根 */
    private static final Map<String, String> NUMERATOR_WORDS = Map.of(
            "qualified", "合格", "completed", "完工", "delivered", "已发货",
            "received", "已收货", "finished", "完工", "passed", "通过");

    /** 分母语义词根 */
    private static final Map<String, String> DENOMINATOR_WORDS = Map.of(
            "report", "报工", "plan", "计划", "order", "订单",
            "total", "总", "target", "目标", "required", "需求");

    /** 一次最多给多少条建议；超过就变成噪声清单 */
    private static final int MAX_SUGGESTIONS = 20;

    @Override
    public List<MetricSuggestionVO> suggest(SemanticModelAggregate model) {
        if (model == null || model.getTables() == null) {
            return List.of();
        }
        Set<String> takenCodes = new LinkedHashSet<>();
        for (MetaMetricEntity metric : model.getMetrics()) {
            if (StringUtils.isNotBlank(metric.getCode())) {
                takenCodes.add(metric.getCode());
            }
        }
        Set<String> takenExprs = new LinkedHashSet<>();
        for (MetaMetricEntity metric : model.getMetrics()) {
            if (StringUtils.isNotBlank(metric.getExpr())) {
                takenExprs.add(MetaExprNormalizer.normalize(metric.getExpr()));
            }
        }

        List<MetricSuggestionVO> out = new ArrayList<>();
        for (MetaTableEntity table : model.getTables()) {
            if (out.size() >= MAX_SUGGESTIONS) {
                break;
            }
            out.addAll(suggestForTable(table, takenCodes, takenExprs));
        }
        return out.size() > MAX_SUGGESTIONS ? out.subList(0, MAX_SUGGESTIONS) : out;
    }

    private List<MetricSuggestionVO> suggestForTable(MetaTableEntity table, Set<String> takenCodes,
                                                     Set<String> takenExprs) {
        Map<String, MetaColumnEntity> measures = new LinkedHashMap<>();
        for (MetaColumnEntity column : table.getColumns()) {
            if (column.getRole() == ColumnRoleEnumVO.MEASURE && StringUtils.isNotBlank(column.getName())) {
                measures.put(column.getName().toLowerCase(Locale.ROOT), column);
            }
        }
        // 一个度量列构不成比率，两个起才有"已完成 ÷ 应完成"的结构
        if (measures.size() < 2) {
            return List.of();
        }

        List<MetricSuggestionVO> out = new ArrayList<>();
        for (Pattern pattern : KNOWN_PATTERNS) {
            if (!measures.containsKey(pattern.numerator) || !measures.containsKey(pattern.denominator)) {
                continue;
            }
            addIfNew(out, table, pattern.numerator, pattern.denominator,
                    pattern.bizName, pattern.caliber, pattern.higherIsBetter, true, takenCodes, takenExprs);
        }
        for (String numerator : measures.keySet()) {
            for (String denominator : measures.keySet()) {
                if (numerator.equals(denominator) || !sameUnitSuffix(numerator, denominator)) {
                    continue;
                }
                if (alreadyKnown(numerator, denominator)) {
                    continue;
                }
                String numeratorWord = headOf(numerator);
                String denominatorWord = headOf(denominator);
                if (!NUMERATOR_WORDS.containsKey(numeratorWord)
                        || !DENOMINATOR_WORDS.containsKey(denominatorWord)) {
                    continue;
                }
                String bizName = DENOMINATOR_WORDS.get(denominatorWord)
                        + NUMERATOR_WORDS.get(numeratorWord) + "率";
                addIfNew(out, table, numerator, denominator, bizName, null,
                        true, false, takenCodes, takenExprs);
            }
        }
        return out;
    }

    private void addIfNew(List<MetricSuggestionVO> out, MetaTableEntity table,
                          String numerator, String denominator,
                          String bizName, String caliber, boolean higherIsBetter, boolean recognized,
                          Set<String> takenCodes, Set<String> takenExprs) {
        String tableName = table.getName();
        String expr = "SUM(" + tableName + "." + numerator + ") * 100.0 / NULLIF(SUM("
                + tableName + "." + denominator + "), 0)";
        if (!takenExprs.add(MetaExprNormalizer.normalize(expr))) {
            return;
        }
        String code = tableName.toLowerCase(Locale.ROOT) + "_" + headOf(numerator) + "_rate";
        if (!takenCodes.add(code)) {
            return;
        }
        String rationale = recognized
                ? numerator + " 与 " + denominator + " 同表同单位，" + numerator + " 是「已完成」、"
                  + denominator + " 是「应当完成」，相除就是" + bizName
                : "结构上是比率（" + numerator + " ÷ " + denominator
                  + "），但这个组合没见过，业务名与口径需你确认";
        out.add(MetricSuggestionVO.builder()
                .code(code)
                .bizName(bizName)
                .expr(expr)
                .requires(List.of(tableName))
                .unit("%")
                .caliberDesc(caliber == null ? "（待补：分子分母的业务边界）" : caliber)
                .description("由列结构推导，值域 0~100，口径 baseFilter 尚未确认")
                .rationale(rationale)
                .numeratorColumn(numerator)
                .denominatorColumn(denominator)
                .higherIsBetter(higherIsBetter)
                .recognized(recognized)
                .build());
    }

    private static boolean alreadyKnown(String numerator, String denominator) {
        return KNOWN_PATTERNS.stream()
                .anyMatch(p -> p.numerator.equals(numerator) && p.denominator.equals(denominator));
    }

    /** 同量纲后缀：qualified_qty 与 report_qty 都是 _qty 才能相除 */
    private static boolean sameUnitSuffix(String a, String b) {
        String suffix = suffixOf(a);
        return !suffix.isEmpty() && suffix.equals(suffixOf(b));
    }

    private static String suffixOf(String column) {
        int i = column.lastIndexOf('_');
        return i > 0 ? column.substring(i + 1) : "";
    }

    private static String headOf(String column) {
        int i = column.lastIndexOf('_');
        return i > 0 ? column.substring(0, i) : column;
    }

    /** 一条已知的比率模式 */
    private static class Pattern {

        private final String numerator;

        private final String denominator;

        private final String bizName;

        private final String caliber;

        private final boolean higherIsBetter;

        Pattern(String numerator, String denominator, String bizName, String caliber, boolean higherIsBetter) {
            this.numerator = numerator;
            this.denominator = denominator;
            this.bizName = bizName;
            this.caliber = caliber;
            this.higherIsBetter = higherIsBetter;
        }
    }
}
