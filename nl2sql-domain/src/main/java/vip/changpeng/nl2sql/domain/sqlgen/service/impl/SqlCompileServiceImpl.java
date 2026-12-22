package vip.changpeng.nl2sql.domain.sqlgen.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.types.common.Identifiers;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.JoinPlanVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.OrderDirectionEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder.DimensionExpressionBuilder;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder.FilterExpressionBuilder;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.builder.ParamBag;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.ISqlDialect;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.SqlDialectFactory;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.join.JoinPathResolver;
import vip.changpeng.nl2sql.types.common.SqlgenConstants;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** SQL 编译器实现。 */
@Service
public class SqlCompileServiceImpl implements ISqlCompileService {

    /** 聚合函数白名单：只有这些能安全地把口径塞进参数位 */
    private static final List<String> AGGREGATES = List.of("SUM", "AVG", "MIN", "MAX", "COUNT");

    /** 单层聚合调用：SUM(x) / COUNT(DISTINCT a.b) / SUM(a*b - c)。 */
    private static final java.util.regex.Pattern AGG_CALL =
            java.util.regex.Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)\\s*\\(\\s*(DISTINCT\\s+)?(.+)\\)$");

    private final SqlDialectFactory dialectFactory;

    public SqlCompileServiceImpl(SqlDialectFactory dialectFactory) {
        this.dialectFactory = dialectFactory;
    }

    /** 参与 SELECT 的一个指标。 */
    private static class MetricPlan {

        private final MetaMetricEntity metric;

        private final String out;

        MetricPlan(MetaMetricEntity metric, String out) {
            this.metric = metric;
            this.out = out;
        }
    }

    @Override
    public CompiledSqlVO compile(QueryIRVO ir, SemanticModelAggregate model, SqlDialectEnumVO dialectCode) {
        ISqlDialect dialect = dialectFactory.of(dialectCode);
        DimensionExpressionBuilder dimensionSql = new DimensionExpressionBuilder(dialect);
        FilterExpressionBuilder filterSql = new FilterExpressionBuilder();

        // 0) 列表模式：只列维度取值，不聚合。
        boolean listing = ir.listing();
        if (listing && ir.getDimensions().isEmpty()) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "列表查询至少要有一个维度字段", "metric 为空时，dimensions 不能为空");
        }

        // 1) 真实指标（比例列与派生列不是语义层指标，表达式要等分项算完）
        List<MetricPlan> plans = resolvePlans(ir, model);

        // 2) 涉及的表 + 事实表
        Set<String> required = collectTables(ir, plans);
        String base = pickBaseTable(plans, required);
        required.add(base);

        // 3) FROM + JOIN；路径由外键图推导，不让模型猜
        JoinPlanVO joins = new JoinPathResolver(model).resolve(base, required);
        assertNoFanOut(joins, plans, model);

        // 4) 口径放 WHERE 还是塞进聚合函数
        boolean inlineFilter = hasConflictingFilters(plans);

        // 5) SELECT + GROUP BY
        List<String> selectItems = new ArrayList<>();
        List<String> groupBy = new ArrayList<>();
        List<String> selectAliases = new ArrayList<>();
        for (DimensionVO dimension : ir.getDimensions()) {
            String expression = dimensionSql.expression(dimension);
            String alias = dimension.alias();
            selectItems.add(expression + " AS " + alias);
            groupBy.add(expression);
            selectAliases.add(alias);
        }

        Map<String, String> exprByOut = new LinkedHashMap<>();
        for (MetricPlan plan : plans) {
            exprByOut.put(plan.out, inlineFilter ? filteredAggregate(plan.metric) : plan.metric.getExpr());
        }
        Map<String, String> exprByKey = new LinkedHashMap<>(exprByOut);
        plans.forEach(plan -> exprByKey.put(plan.metric.getCode(), exprByOut.get(plan.out)));

        for (MetricRefVO ref : ir.getMetrics()) {
            if (ref.ratio()) {
                exprByOut.put(ref.outputName(), ratioExpr(ref, exprByKey));
            }
        }
        for (MetricRefVO ref : ir.getMetrics()) {
            if (ref.hasPost()) {
                exprByOut.put(ref.outputName(), postExpr(ref, exprByKey, ir, model, dimensionSql));
            }
        }
        for (MetricRefVO ref : ir.getMetrics()) {
            String out = ref.outputName();
            String expression = exprByOut.get(out);
            if (expression == null) {
                throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                        "指标表达式缺失: " + out, "编译器内部错误，请检查比例与派生列的表达式收集");
            }
            selectItems.add(expression + " AS " + out);
            selectAliases.add(out);
        }

        // 6) WHERE
        ParamBag params = new ParamBag();
        List<String> where = new ArrayList<>();
        if (!inlineFilter) {
            String common = plans.isEmpty() ? null : blankToNull(baseFilterOf(plans.get(0).metric));
            if (common != null) {
                // 口径由语义层控制，是唯一被原样拼入的片段
                where.add("(" + common + ")");
            }
        }
        for (FilterVO filter : ir.getFilters()) {
            where.add(filterSql.where(filter, params));
        }
        appendTimeRange(ir.getTimeRange(), where, params);

        // HAVING 只在有 GROUP BY 时输出：没有分组时它等价于"整体是否满足"， 结果是恒真（一行）或恒假（零行），两种都不是用户想要的
        if (!ir.getHaving().isEmpty() && groupBy.isEmpty()) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "「筛选统计值」必须配合分组维度才有意义（现在没有任何分组）",
                    "例如「各区域的订单总额超过 100 万的」");
        }

        // 7) 拼装
        StringBuilder sql = new StringBuilder("SELECT ")
                .append(listing ? "DISTINCT " : "")
                .append(String.join(", ", selectItems)).append('\n')
                .append("FROM ").append(base).append('\n')
                .append(joins.getSql());
        if (!where.isEmpty()) {
            sql.append("WHERE ").append(String.join("\n  AND ", where)).append('\n');
        }
        if (listing) {
            // DISTINCT 结果按第一个维度升序：列取值时按字典序读起来最自然
            sql.append("ORDER BY ").append(selectAliases.get(0)).append('\n');
        } else if (!groupBy.isEmpty()) {
            sql.append("GROUP BY ").append(String.join(", ", groupBy)).append('\n');
            sql.append(havingClause(ir, exprByOut, params, filterSql));
            // 排序键：时间序列按时间维度，其余按第一个指标值。
            sql.append("ORDER BY ")
                    .append(ir.sortsByTimeDimension() ? selectAliases.get(0) : plans.get(0).out)
                    .append(OrderDirectionEnumVO.ASC.getCode().equals(ir.getOrderBy()) ? " ASC" : " DESC")
                    .append('\n');
        }
        sql.append(dialect.limitClause(effectiveLimit(ir.getLimit())));

        CompiledSqlVO compiled = new CompiledSqlVO(sql.toString(), params.values(), selectAliases);
        // 占位符与参数必须双向一致，否则执行期才炸，或者参数被静默丢弃
        compiled.verify();
        return compiled;
    }

    // 指标

    private List<MetricPlan> resolvePlans(QueryIRVO ir, SemanticModelAggregate model) {
        List<MetricPlan> plans = new ArrayList<>();
        for (MetricRefVO ref : ir.getMetrics()) {
            // 比例列与派生列都不是语义层里的指标：漏了这一支，模型写 {"code":"order_amount_mom","post":…} 时会得到"指标不存在: order_amount_mom"
            if (ref.ratio() || ref.hasPost()) {
                continue;
            }
            MetaMetricEntity metric = model.findMetric(ref.getCode()).orElse(null);
            if (metric == null) {
                throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                        "指标不存在: " + ref.getCode(),
                        "可用指标: " + model.getMetrics().stream().map(MetaMetricEntity::getCode).toList());
            }
            plans.add(new MetricPlan(metric, ref.outputName()));
        }

        if (plans.isEmpty() && !ir.listing()) {
            // 两种情况的措辞必须分开：模型看到"只有比例列"会去找 ratioOf， 而它实际写的是 post，改错方向的成本是再烧一次模型调用
            boolean onlyDerived = ir.getMetrics().stream().anyMatch(MetricRefVO::hasPost);
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    (onlyDerived ? "只有派生列、没有源指标: " : "只有比例列、没有分子分母指标: ")
                            + ir.metricOutputNames(),
                    onlyDerived
                            ? "把 post.of 引用的源指标也写进 metrics，用户才能核对原值"
                            : "把 ratioOf 里引用的两个指标也写进 metrics");
        }
        return plans;
    }

    private Set<String> collectTables(QueryIRVO ir, List<MetricPlan> plans) {
        Set<String> required = new LinkedHashSet<>();
        plans.forEach(plan -> required.addAll(plan.metric.getRequires() == null
                ? List.<String>of() : plan.metric.getRequires()));
        ir.getDimensions().forEach(dimension -> required.add(tableOf(dimension.getField())));
        ir.getFilters().forEach(filter -> required.add(tableOf(filter.getField())));
        if (ir.getTimeRange() != null && StringUtils.isNotBlank(ir.getTimeRange().getField())) {
            required.add(tableOf(ir.getTimeRange().getField()));
        }
        return required;
    }

    /** 事实表：第一个指标声明的第一个依赖表优先，否则取任意涉及的表。 */
    private String pickBaseTable(List<MetricPlan> plans, Set<String> required) {
        if (!plans.isEmpty() && plans.get(0).metric.getRequires() != null
                && !plans.get(0).metric.getRequires().isEmpty()) {
            return plans.get(0).metric.getRequires().get(0);
        }
        if (required.isEmpty()) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "没有可查询的表", "请补充指标或维度");
        }
        return required.iterator().next();
    }

    /** 行膨胀检测：JOIN 走到"多"端会把事实行复制，SUM/AVG 会被重复累加。 */
    private void assertNoFanOut(JoinPlanVO joins, List<MetricPlan> plans, SemanticModelAggregate model) {
        if (!joins.fanOut()) {
            return;
        }
        for (MetricPlan plan : plans) {
            if (!isAdditive(plan.metric)) {
                continue;
            }
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "指标「" + plan.metric.getBizName() + "」不能按 " + joins.getFanOutTable()
                            + " 维度统计：JOIN 到该表会复制事实行，聚合结果会被重复累加",
                    sameGrainSuggestion(model, joins.getFanOutTable()));
        }
    }

    /** 指标表达式是否会被行膨胀影响。 */
    private boolean isAdditive(MetaMetricEntity metric) {
        if (metric == null || metric.getExpr() == null) {
            return false;
        }
        String expr = metric.getExpr().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (expr.contains("SUM(") || expr.contains("AVG(")) {
            return true;
        }
        return expr.contains("COUNT(") && !expr.contains("COUNT(DISTINCT");
    }

    /** 给模型/运维一个可执行的下一步：同粒度指标有哪些。 */
    private String sameGrainSuggestion(SemanticModelAggregate model, String fanOutTable) {
        String candidates = model.getMetrics().stream()
                .filter(metric -> metric.getRequires() != null
                        && metric.getRequires().contains(fanOutTable))
                .map(metric -> metric.getCode() + "(" + metric.getBizName() + ")")
                .distinct()
                .collect(Collectors.joining("、"));
        return candidates.isEmpty()
                ? "该维度没有同粒度指标：请在语义层新增，或改用其他统计口径"
                : "同粒度指标：" + candidates + "；或用这些指标重新提问";
    }

    // 派生表达式

    /** 同粒度比例：CAST((分子) / NULLIF((分母), 0) AS DECIMAL(18,6))。 */
    private String ratioExpr(MetricRefVO ref, Map<String, String> exprByKey) {
        List<String> pair = ref.getRatioOf();
        if (pair == null || pair.size() != 2) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "比例 " + ref.getCode() + " 必须是 [分子, 分母] 两项", (String) null);
        }
        String numerator = exprByKey.get(pair.get(0));
        String denominator = exprByKey.get(pair.get(1));
        if (numerator == null || denominator == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "比例 " + ref.getCode() + " 引用的指标没有出现在本次查询里: " + pair,
                    "分子分母必须同时写进 metrics");
        }
        return "CAST((" + numerator + ") / NULLIF((" + denominator + "), 0) AS DECIMAL(18,6))";
    }

    /** 后置算子：把"已经聚合出来的列"再喂给窗口函数。 */
    private String postExpr(MetricRefVO ref, Map<String, String> exprByKey, QueryIRVO ir,
                            SemanticModelAggregate model, DimensionExpressionBuilder dimensionSql) {
        PostRefVO post = ref.getPost();
        PostOpEnumVO op = post.opEnum();
        if (op == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "不认识的派生算子: " + post.getOp(),
                    "可用: RATIO_TO_TOTAL(占总额比例) / CUMULATIVE(累计) / MOM(环比) / YOY(同比)");
        }

        // 派生列不能与语义层已有指标同名：编译器是唯一直接产出 SQL 的地方， 若允许重名，表头会出现两个名字相同、含义不同的列，"看数字猜口径"从此失效
        MetaMetricEntity clash = model.findMetric(ref.getCode()).orElse(null);
        if (clash != null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "派生列名 " + ref.getCode() + " 与已有指标「" + clash.getBizName() + "」重名",
                    "换一个列名，例如 " + (post.getOf() == null ? ref.getCode() : post.getOf())
                            + op.getSuffix());
        }
        if (post.getOf() == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "派生列 " + ref.outputName() + " 没有指明源指标",
                    "post 里要写 {\"op\":\"" + op.name() + "\",\"of\":\"源指标code\"}");
        }
        String source = exprByKey.get(post.getOf());
        if (source == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "派生列 " + ref.outputName() + " 引用的源指标「" + post.getOf() + "」没有出现在本次查询里",
                    "把源指标也写进 metrics，用户才能既看到原值又看到派生值");
        }
        String agg = "(" + source + ")";

        if (op == PostOpEnumVO.RATIO_TO_TOTAL) {
            // 窗口不需要 ORDER BY：占比的分母是"全部行合计"，与行的先后无关
            return "CAST(" + agg + " / NULLIF(SUM(" + agg + ") OVER (), 0) AS DECIMAL(18,6))";
        }

        DimensionVO time = timeDimension(ir);
        if (time == null) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "「" + ref.outputName() + "」需要按时间排序才有意义，但这次查询没有时间维度",
                    "例如「每个月的订单总额」——先按月/季/年分组，再算累计或环比");
        }
        String order = dimensionSql.expression(time);

        if (op == PostOpEnumVO.CUMULATIVE) {
            return "SUM(" + agg + ") OVER (ORDER BY " + order + ")";
        }

        // 环比 / 同比：偏移量由粒度决定（月 12、季 4、周 52），不写死
        int offset = op.lagOffset(time.grainEnum());
        String lag = offset == 1
                ? "LAG(" + agg + ") OVER (ORDER BY " + order + ")"
                : "LAG(" + agg + ", " + offset + ") OVER (ORDER BY " + order + ")";
        return "CAST((" + agg + " - " + lag + ") / NULLIF(" + lag + ", 0) AS DECIMAL(18,6))";
    }

    /** 第一个时间粒度维度（累计/环比/同比的窗口顺序依据）。 */
    private DimensionVO timeDimension(QueryIRVO ir) {
        for (DimensionVO dimension : ir.getDimensions()) {
            if (dimension.getGrain() != null && !dimension.bucketized()) {
                return dimension;
            }
        }
        return null;
    }

    // 口径

    /** 多指标之间的口径是否不同。 */
    private boolean hasConflictingFilters(List<MetricPlan> plans) {
        Set<String> distinct = new LinkedHashSet<>();
        for (MetricPlan plan : plans) {
            distinct.add(String.valueOf(blankToNull(baseFilterOf(plan.metric))));
        }
        return distinct.size() > 1;
    }

    private String baseFilterOf(MetaMetricEntity metric) {
        return metric.getCaliber() == null ? null : metric.getCaliber().getBaseFilter();
    }

    /** 把口径包进聚合函数：SUM(x) + 口径 → SUM(CASE WHEN 口径 THEN x END)。 */
    private String filteredAggregate(MetaMetricEntity metric) {
        String expr = metric.getExpr() == null ? "" : metric.getExpr().trim();
        String filter = blankToNull(baseFilterOf(metric));
        if (filter == null) {
            return expr;
        }
        java.util.regex.Matcher matcher = AGG_CALL.matcher(expr);
        if (!matcher.matches()) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "指标「" + metric.getBizName() + "」的口径与其他指标不同，且它的表达式不是单一聚合函数，"
                            + "无法与其它指标合并成一条查询",
                    "请把这个指标单独问一次");
        }
        String agg = matcher.group(1).toUpperCase(Locale.ROOT);
        String distinct = matcher.group(2) == null ? "" : "DISTINCT ";
        String argument = matcher.group(3).trim();
        if (!AGGREGATES.contains(agg)) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "指标「" + metric.getBizName() + "」用了不支持的聚合函数 " + agg,
                    "支持 " + String.join(" / ", AGGREGATES));
        }
        if ("*".equals(argument)) {
            return agg + "(CASE WHEN " + filter + " THEN 1 END)";
        }
        return agg + "(" + distinct + "CASE WHEN " + filter + " THEN " + argument + " END)";
    }

    // 其他片段

    private String havingClause(QueryIRVO ir, Map<String, String> exprByOut,
                                ParamBag params, FilterExpressionBuilder filterSql) {
        if (ir.getHaving().isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (FilterVO filter : ir.getHaving()) {
            // HAVING 可能按指标编码写、也可能按别名写，这里统一折成输出列名。
            MetricRefVO ref = ir.metricRef(filter.getField());
            FilterVO resolved = ref == null ? filter
                    : new FilterVO(ref.outputName(), filter.getOp(), filter.getValues());
            parts.add(filterSql.having(resolved, exprByOut, params));
        }
        return "HAVING " + String.join("\n   AND ", parts) + '\n';
    }

    /** 时间区间。 */
    private void appendTimeRange(TimeRangeVO range, List<String> where, ParamBag params) {
        if (range == null || StringUtils.isBlank(range.getField())) {
            return;
        }
        String field = range.getField();
        if (range.getFrom() != null) {
            where.add(field + " >= " + params.add(parseDate(range.getFrom(), "开始时间")));
        }
        if (range.getTo() != null) {
            where.add(field + " < " + params.add(parseDate(range.getTo(), "结束时间").plusDays(1)));
        }
    }

    private LocalDate parseDate(String raw, String label) {
        try {
            return LocalDate.parse(raw);
        } catch (RuntimeException e) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    label + "不是合法日期: " + raw, "请使用 yyyy-MM-dd 格式");
        }
    }

    private int effectiveLimit(Integer limit) {
        return limit == null ? SqlgenConstants.DEFAULT_LIMIT : Math.min(limit, SqlgenConstants.MAX_LIMIT);
    }

    /** 取字段的宿主表。 */
    private String tableOf(String qualified) {
        String table = Identifiers.tablePart(qualified);
        if (StringUtils.isBlank(table)) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "字段必须是 表名.列名 形式: " + qualified, "请使用语义层中已配置的全限定列名");
        }
        return table;
    }

    private String blankToNull(String value) {
        return StringUtils.isBlank(value) ? null : value;
    }
}
