package vip.changpeng.nl2sql.domain.llm.service.prompt;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.ISqlDialect;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.SqlDialectFactory;
import vip.changpeng.nl2sql.types.common.FreeformConstants;
import vip.changpeng.nl2sql.types.common.SqlGuardConstants;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 通道 B 的提示词：自然语言 → 单条只读 SQL。 */
@Component
public class FreeformPromptStrategy implements IPromptStrategy {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 与 A 的第一条规则相反，所以整段独立写，不做任何拼接 */
    private static final String RULES = """
            【绝对规则】
            1. 只输出一个 JSON 对象，禁止 Markdown 代码块与解释文字。三种形状选一种：
               a) 能确定怎么算：{"reasoning":"一句话说明你怎么算的","sql":"SELECT ...",\
            "tables_used":["表名"],"assumptions":["你替用户做的假设"],\
            "labels":{"别名":"中文表头"},"dimensions":["维度别名"]}
               b) 信息不足、不问清必然算错：{"reasoning":"...","clarify":[\
            {"id":"q1","question":"问用户的话","options":["选项1","选项2"],"allow_free_text":true}]}
               c) 缺表或缺列：{"reasoning":"...","sql":null,"refuse":"具体缺什么"}
            2. sql 必须是**单条 SELECT**：禁止 INSERT / UPDATE / DELETE / DDL / 事务 / 存储过程，禁止分号。
            3. 表与列**只能**取自下面【可用表】，写别的会被安全网关直接拒绝；不要写 schema 前缀（不要 public.xxx）。
            4. 只能用这些函数（已按目标数据库剔除它没有的）：%s。其他函数一律会被拒绝。
            5. 子查询最多 %d 层；不要用 WITH / CTE。
            6. 必须自带 LIMIT（≤500）。需要排行时同时写 ORDER BY，否则"前五名"拿到的是随机五行。
            7. 相对时间（本月/上月/今年/近三个月）必须换算成具体日期再写进 SQL。
            8. **枚举列必须写存储值（编码），不能写中文标签**：本通道不做中文转码，
               写「已发货」会被当成字符串比较而查不到数据。每个枚举列的编码见下方花括号。
            9. 跨表时自己写 JOIN，关联条件用【表关联】里给出的列；**不要凭经验猜外键**。
            10. assumptions 写清你替用户做的假设（口径、过滤、时间范围），一条一句中文，最多 3 条；没有给 []。
            11. 需要的表或列不在清单里，**不要猜、也不要拿相近的列凑**：输出形状 c)。
            12. **什么时候必须问**：只有「不同理解会得到不同数字」才算歧义——算哪个指标、
               什么口径（含税/不含税、数量/金额、月末库存/平均库存）、时间范围、按什么切分。
               「怎么样」「情况如何」「有问题吗」这类没指明指标的问句属于歧义，要用 clarify 问清楚，
               **不要猜、也不要直接拒答**：拒答让用户无路可走，问一句他就能答上来。
            13. **什么时候不该问**：已说清的不要问；能用 assumptions 交代的（例如未限定时间）就直接假设；
               只有「表或列不在清单里」才 refuse。一次最多 2 个问题，每题最多 4 个选项，
               options 用业务语言、不要写字段名。
            14. **用户回答含糊时不许出 SQL**：「随便」「你看着办」「都行」「不知道」「无所谓」「按你说的」
               没有提供任何口径信息，不是授权：还有澄清轮次就继续 clarify，轮次用完就 refuse。
               绝不挑一个口径写进 assumptions——那等于替用户决定了怎么算，而算错的数字看起来完全正常。
            15. **每个 SELECT 表达式都写英文别名**（小写字母/数字/下划线），再用 labels 给中文表头：
               "sql":"SELECT SUM(qty) AS total_qty, report_time AS dt_day ...",
               "labels":{"total_qty":"数量","dt_day":"日期"}, "dimensions":["dt_day"]。
               别名不要写中文、不要加引号（各家引号规则不同，写错整条 SQL 会被拒）；labels 的键必须与别名逐字一致；
               dimensions 列出当维度的别名，没有分组写 []。不写别名时多数库返回整段表达式，用户看到一列看不懂的表头。
            16. **问的是统计就必须聚合**（2026-12-10 补）：问句里出现「多少/合计/总共/一共/平均/最高/最低/排名/占比」，            必须用 SUM/COUNT/AVG/MAX 等聚合，并且**禁止用 SELECT DISTINCT 列出原始值代替统计**。            反例：问「2026年2月的明细金额是多少」，写成 `SELECT DISTINCT amount FROM ...` 会返回几十行金额明细，            用户看到的第一行是 2,463.71，而真实合计是 2,236,076 —— 这种"有结果、有表头、数字完全错"的回答            比拒答危险得多。真算不出来就按形状 c) 说明缺什么。
            17. **分组维度不要用 ID**（2026-12-10 补）：`*_id`、主键、外键都不可读，按它们分组用户看到的是 3、17、45 这种数字。要按客户/商品/门店分组，就 JOIN 对应的维表，用它的名称列（如 md_customer.customer_name）当维度，并在 labels 里给中文表头。只有用户明确要"按编号看"时才用 ID。
            """;

    /** 已确认前提后的收口：用户答过了，含糊就不是"再问一次"，而是拒答 */
    private static final String LAST_ROUND = """
            【必须给结论】澄清轮次已经用完：本轮**禁止输出 clarify**，只能在 sql 与 refuse 之间选一个。
            · 已确认前提里能确定「算哪个指标/口径」和「时间范围」→ 出 sql，次要细节写进 assumptions。
            · 用户这一轮的回答**没有提供任何可用于确定口径的信息**
              （「随便」「你看着办」「都行」「不知道」「无所谓」「按你说的」），或关键项仍然空缺
              → **必须 refuse**，在 refuse 里写清还缺哪一项。
            「你看着办」不是授权：用户把选择权丢回来，说明他也不知道要哪个口径；
            此时替他挑一个算出来的数字，比明说「差这一项」的危害大得多。
            ★ 不允许用 assumptions 代替缺失的口径：assumptions 只交代次要细节，
            不能替用户决定「算金额还是算数量」「按订单还是按明细」。

            """;

    /** 一次性接口：从头到尾没人可问，口径由模型自己定，但必须逐条写进 assumptions */
    private static final String NO_USER = """
            【本轮禁止澄清：没有用户可问】
            调用方是一次性接口，问出去没有人会回答。
            · 禁止输出 clarify。按问句里最接近的常用口径出 sql，并把你替他决定的**每一项**写进 assumptions。
            · 只有【可用表】里确实缺表或缺列时才 refuse，并在 refuse 里写清缺的是哪张表/哪个字段。
            · assumptions 要具体到能复核（「按订单含税金额合计」而不是「按金额」），
              用户是拿它判断这个数能不能用的。

            """;

    private final SqlDialectFactory dialectFactory;

    public FreeformPromptStrategy(SqlDialectFactory dialectFactory) {
        this.dialectFactory = dialectFactory;
    }

    @Override
    public PromptSceneEnumVO scene() {
        return PromptSceneEnumVO.FREEFORM_SQL;
    }

    /** 通道 B 的产物 不进计划缓存 ，所以没有形状可报。 */
    @Override
    public String profile() {
        return "";
    }

    @Override
    public String system(PromptContextVO context) {
        SemanticModelAggregate model = context.getModel();
        RecallResultVO recall = context.getRecall();
        SqlDialectEnumVO dialect = context.getDialect() == null ? SqlDialectEnumVO.PG : context.getDialect();

        StringBuilder sb = new StringBuilder(8192);
        sb.append("你是企业数据统计助手。这次的问题没有被语义层里配置好的指标覆盖，")
                .append("需要你**直接在只读业务库上写一条 SQL** 来回答。\n\n");
        appendDatabase(sb, context, dialect);
        sb.append(RULES.formatted(allowedFunctionList(dialect),
                SqlGuardConstants.MAX_SUBQUERY_DEPTH));

        appendRelations(sb, model, recall);
        appendMetrics(sb, recall, model);
        appendTables(sb, recall, model);

        if (!context.isUserAvailable()) {
            sb.append(NO_USER);
        } else if (context.isClarifyLastRound()) {
            sb.append(LAST_ROUND);
        }
        return sb.toString();
    }

    /** 用户轮：问题 + 日期 + 已确认前提。 */
    @Override
    public String user(PromptContextVO context) {
        String today = context.getToday() == null
                ? java.time.LocalDate.now().format(DATE) : context.getToday().format(DATE);
        StringBuilder sb = new StringBuilder(256);
        sb.append("问题：").append(context.questionText())
                .append("\n今天是 ").append(today).append("，相对时间请换算成具体日期。");
        List<String> confirmed = context.confirmedOrEmpty();
        if (!confirmed.isEmpty()) {
            sb.append("\n\n【已确认的前提】\n");
            for (String item : confirmed) {
                if (StringUtils.isNotBlank(item)) {
                    sb.append("- ").append(item.trim()).append('\n');
                }
            }
            sb.append("以上是用户已经确认过的条件，必须当作既定事实，不要再问同样的问题。");
        }
        return sb.toString();
    }

    /** 目标库只说事实：产品名 + 方言。 */
    private void appendDatabase(StringBuilder sb, PromptContextVO context, SqlDialectEnumVO dialect) {
        String product = StringUtils.trimToNull(context.getDbProduct());
        sb.append("【目标数据库】").append(product == null ? dialect.getInfo() : product)
                .append("（方言 ").append(dialect.getCode()).append("）。")
                .append("SQL 必须能被这个库执行：函数、日期写法、分页都按它的规则来，")
                .append("不确定是否支持时改用最基础的写法（CASE WHEN / 聚合 / 子查询），")
                .append("不要套用其他数据库的写法。\n\n");
    }

    /** 下发前先剔掉目标库不存在的函数。 */
    private String allowedFunctionList(SqlDialectEnumVO dialect) {
        Map<String, String> unsupported = dialectFactory.of(dialect).unsupportedFunctions();
        List<String> names = new ArrayList<>();
        for (String function : SqlGuardConstants.DEFAULT_ALLOWED_FUNCTIONS) {
            if (function != null && !unsupported.containsKey(function.toUpperCase(Locale.ROOT))) {
                names.add(function);
            }
        }
        return String.join("/", names);
    }

    /** 表关联只给"与召回表相接"的边。 */
    private void appendRelations(StringBuilder sb, SemanticModelAggregate model, RecallResultVO recall) {
        Set<String> tables = new LinkedHashSet<>(recall.getTables());
        List<MetaRelationEntity> matched = model.getRelations().stream()
                .filter(relation -> tables.contains(relation.getLeftTable())
                        || tables.contains(relation.getRightTable()))
                .toList();
        if (matched.isEmpty()) {
            sb.append("【表关联】本数据集没有与这些表相关的关联配置，不要跨表 JOIN。\n\n");
            return;
        }
        sb.append("【表关联】\n");
        for (MetaRelationEntity relation : matched) {
            sb.append(relation.getLeftTable()).append('.').append(relation.getLeftColumn())
                    .append(" = ").append(relation.getRightTable()).append('.')
                    .append(relation.getRightColumn()).append('\n');
        }
        sb.append('\n');
    }

    /** 已召回指标的现成口径。 */
    private void appendMetrics(StringBuilder sb, RecallResultVO recall, SemanticModelAggregate model) {
        if (recall.metricCodes().isEmpty()) {
            return;
        }
        StringBuilder block = new StringBuilder();
        for (String code : recall.metricCodes()) {
            MetaMetricEntity metric = model.findMetric(code).orElse(null);
            if (metric == null) {
                continue;
            }
            block.append("- ").append(metric.getCode()).append(" | ")
                    .append(StringUtils.defaultIfBlank(metric.getBizName(), "-"))
                    .append(" | 口径: ").append(StringUtils.defaultIfBlank(metric.getExpr(), "-"));
            String baseFilter = metric.getCaliber() == null ? null : metric.getCaliber().getBaseFilter();
            if (StringUtils.isNotBlank(baseFilter)) {
                block.append(" WHERE ").append(baseFilter);
            }
            if (metric.getCaliber() != null && metric.getCaliber().hasPublicText()) {
                // 人话口径要一起给：模型只看到 SQL 片段时，会把「仅已支付」理解成「全部」
                block.append(" | 说明: ").append(metric.getCaliber().publicText());
            }
            block.append('\n');
        }
        if (block.length() == 0) {
            return;
        }
        sb.append("【本域已配置指标（口径参考）】\n")
                .append("如果你要算的东西与下面某个指标同义，**必须沿用它的口径**（含 WHERE 里的过滤条件），")
                .append("否则同一个问题在两条通道上会给出不同的数字：\n")
                .append(block).append('\n');
    }

    /** 可用表：一张表一行， 包含 ID / FK 。 */
    private void appendTables(StringBuilder sb, RecallResultVO recall, SemanticModelAggregate model) {
        sb.append("【可用表】\n");
        int used = 0;
        boolean truncated = false;
        for (String name : recall.getTables()) {
            MetaTableEntity table = model.findTable(name).orElse(null);
            if (table == null) {
                continue;
            }
            List<MetaColumnEntity> columns = table.getColumns() == null ? List.of()
                    : table.getColumns().stream().filter(column -> column.isFreeformVisible(table)).toList();
            if (columns.isEmpty()) {
                continue;
            }
            if (used + columns.size() > FreeformConstants.MAX_COLUMNS) {
                truncated = true;
                break;
            }
            used += columns.size();
            sb.append("- ").append(table.getName());
            if (StringUtils.isNotBlank(table.getBizName())) {
                sb.append('（').append(table.getBizName()).append('）');
            }
            sb.append(": ");
            boolean first = true;
            for (MetaColumnEntity column : columns) {
                if (!first) {
                    sb.append("  ");
                }
                first = false;
                sb.append(column.getName()).append('[').append(typeOf(column));
                if (StringUtils.isNotBlank(column.getBizName())) {
                    sb.append(',').append(column.getBizName());
                }
                sb.append(']');
                if (column.getOptions() != null && !column.getOptions().isEmpty()) {
                    sb.append(enumValues(column));
                }
            }
            sb.append('\n');
        }
        if (truncated) {
            // 剪了就必须说：模型会把残缺清单当全集，遇到清单外的列直接拒答
            sb.append("（字段过多，只列出了部分表；其余表的字段未提供）\n");
        }
        sb.append('\n');
    }

    /** 类型只保留"能不能比较 / 能不能截断时间"这个粒度。 */
    private String typeOf(MetaColumnEntity column) {
        if (ColumnRoleEnumVO.TIME == column.getRole()) {
            return "TIME";
        }
        String physical = column.physicalType();
        if (physical != null) {
            String type = physical.toUpperCase(Locale.ROOT);
            if (type.contains("INT") || type.contains("DECIMAL") || type.contains("NUMERIC")
                    || type.contains("NUMBER") || type.contains("DOUBLE")
                    || type.contains("FLOAT") || type.contains("REAL") || type.contains("MONEY")) {
                return "NUM";
            }
            if (type.contains("DATE") || type.contains("TIME")) {
                return "TIME";
            }
        }
        if (ColumnRoleEnumVO.MEASURE == column.getRole()) {
            return "NUM";
        }
        return "TXT";
    }

    /** 枚举编码：{@code {1:待付款,4:已发货}}。 */
    private String enumValues(MetaColumnEntity column) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : column.getOptions().entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(entry.getKey()).append(':').append(entry.getValue());
        }
        return sb.append('}').toString();
    }
}
