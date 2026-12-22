package vip.changpeng.nl2sql.domain.llm.service.prompt;

import org.apache.commons.lang3.StringUtils;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/** 通道 A 的提示词：自然语言 → 查询 IR。 */
public class IrPromptStrategy implements IPromptStrategy {

    /** 召回相关内容的落点，见 PromptLayoutEnumVO 的实测说明 */
    private final PromptLayoutEnumVO layout;

    public IrPromptStrategy(PromptLayoutEnumVO layout) {
        this.layout = layout == null ? PromptLayoutEnumVO.LEGACY : layout;
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 指标索引全量下发的上限。 */
    private static final int MAX_METRIC_INDEX = 200;

    /** 【可用字段】的列数预算。 */
    private static final int MAX_PROMPT_COLUMNS = 80;

    @Override
    public PromptSceneEnumVO scene() {
        return PromptSceneEnumVO.ASK_IR;
    }

    /** 布局决定段结构与缓存断点，必须进计划缓存的 key（见 PlanCacheKeyVO） */
    @Override
    public String profile() {
        return layout.getCode();
    }

    @Override
    public String system(PromptContextVO context) {
        SemanticModelAggregate model = context.getModel();
        RecallResultVO recall = context.getRecall();
        StringBuilder sb = new StringBuilder(4096);

        sb.append("你是企业数据统计助手：把客服提问翻译成结构化查询 JSON（IR），由系统编译成 SQL 执行。")
                .append("你没有写 SQL 的权限，输出 SQL 会被拒绝。\n\n");
        sb.append(RULES);

        sb.append("\n【表关联】\n");
        for (MetaRelationEntity relation : model.getRelations()) {
            sb.append(relation.getLeftTable()).append('.').append(relation.getLeftColumn())
                    .append(" = ").append(relation.getRightTable()).append('.')
                    .append(relation.getRightColumn()).append('\n');
        }
        sb.append('\n');

        if (PromptLayoutEnumVO.SPLIT == layout) {
            // 数据段整体下移到用户轮：系统段从此按数据集恒定， 前缀缓存不再被"这次召回了哪些指标"切断
            sb.append(SPLIT_HINT);
        } else {
            appendDataSections(sb, context);
        }
        return sb.toString();
    }

    /** 用户轮：问题 + 业务日期。 */
    @Override
    public String user(PromptContextVO context) {
        String today = context.getToday() == null
                ? java.time.LocalDate.now().format(DATE) : context.getToday().format(DATE);
        StringBuilder sb = new StringBuilder();
        if (PromptLayoutEnumVO.SPLIT == layout) {
            appendDataSections(sb, context);
            sb.append('\n');
        }
        sb.append("问题：").append(context.questionText())
                .append("\n今天是 ").append(today).append("，相对时间请换算成具体日期。");
        // 数据截止日是必须下发的第二条时间信息： 「今天」只说明日历日期，不说明这个库有没有那段时间的数据。
        if (context.getDataThroughDate() != null) {
            sb.append("\n本域数据截止到 ").append(context.getDataThroughDate().format(DATE))
                    .append("。相对时间（上个月、最近一个月、本季度等）若按今天算会晚于这个日期，")
                    .append("请以数据截止日为基准换算——否则查出来一定是空。")
                    .append("周期语义指标（MRR/月活等）的“最新周期”也指这个日期所在的周期。");
        }
        return sb.toString();
    }

    // 各段

    /** 召回相关的那几段：范围提示、指标、指标索引、字段、输出示例。 */
    private void appendDataSections(StringBuilder sb, PromptContextVO context) {
        appendScopeWarning(sb, context.getRecall());
        appendTables(sb, context);
        appendMetrics(sb, context);
        appendMetricIndex(sb, context);
        appendColumns(sb, context);
        sb.append("\n【输出示例】（字段名取自本域语义层，只示范结构）\n")
                .append(outputExample(context));
    }

    /** 【可用表】：这次召回命中的表，带业务名、粒度与说明。 */
    private void appendTables(StringBuilder sb, PromptContextVO context) {
        SemanticModelAggregate model = context.getModel();
        StringBuilder body = new StringBuilder();
        for (String name : context.getRecall().getTables()) {
            Optional<MetaTableEntity> found = model.findTable(name);
            if (found.isEmpty()) {
                continue;
            }
            MetaTableEntity table = found.get();
            body.append("- ").append(table.getName()).append(" | ").append(blankToDash(table.getBizName()));
            if (StringUtils.isNotBlank(table.getGrain())) {
                body.append(" | 粒度: ").append(table.getGrain());
            }
            if (StringUtils.isNotBlank(table.getDescription())) {
                body.append(" | ").append(StringUtils.abbreviate(table.getDescription(), 80));
            }
            body.append('\n');
        }
        if (body.length() > 0) {
            sb.append("\n【可用表】（范围只限这几张，引用清单外的表一律判为编造）\n").append(body);
        }
    }

    /** 宽范围兜底：库太大，召回没能收敛，字段只给了命中的那几个。 */
    private void appendScopeWarning(StringBuilder sb, RecallResultVO recall) {
        if (!recall.isScopeTooWide()) {
            return;
        }
        sb.append("【注意：本次没能收敛到具体业务对象】\n")
                .append("问题涉及的表太多（共 ").append(recall.getTables().size())
                .append(" 张），系统只提供了表清单与**本问句直接命中的少数几个字段**，没有完整字段清单。\n")
                .append("· 如果问题只需要一个总量（不分组、不按字段筛选），可以照常回答；\n")
                .append("· 如果需要分组维度或筛选其它字段，必须拒答，只输出 ")
                .append("{\"unsupported\": \"问题涉及范围过大，请指明业务对象（某张表或某类指标）\"}。\n\n");
    }

    private void appendMetrics(StringBuilder sb, PromptContextVO context) {
        RecallResultVO recall = context.getRecall();
        SemanticModelAggregate model = context.getModel();
        sb.append("【可用指标】\n");
        if (recall.metricCodes().isEmpty()) {
            // 空指标不等于"答不了"：这句话缺失时，模型会把「有哪些类目」也判成无解
            sb.append("（本次召回没有命中任何指标。若问题本身没有统计口径，按规则 7 输出 metric=null 的列表查询；")
                    .append("若有统计口径则必须拒答。）\n");
        }
        for (String code : recall.metricCodes()) {
            Optional<MetaMetricEntity> found = model.findMetric(code);
            if (found.isEmpty()) {
                continue;
            }
            MetaMetricEntity metric = found.get();
            sb.append("- ").append(metric.getCode()).append(" | ").append(metric.getBizName())
                    .append(" | 单位: ").append(blankToDash(metric.getUnit()))
                    .append(" | 口径: ").append(blankToDash(metric.getExpr()));
            // 业务定义与 SQL 表达式分开写：模型挑指标靠的是"这个口径算的是什么"， 只给 SUM(t_order.amount) 它无法判断「实收」和「应收」的区别
            if (metric.getCaliber() != null && metric.getCaliber().hasPublicText()) {
                sb.append(" | 定义: ").append(metric.getCaliber().publicText());
            }
            String baseFilter = metric.getCaliber() == null ? null : metric.getCaliber().getBaseFilter();
            if (baseFilter != null && !baseFilter.isBlank()) {
                sb.append(" WHERE ").append(baseFilter);
            }
            if (metric.getAliases() != null && !metric.getAliases().isEmpty()) {
                sb.append(" | 别名: ").append(String.join("/", metric.getAliases()));
            }
            // 默认时间列必须下发。
            if (metric.hasDefaultTimeColumn()) {
                sb.append(" | 默认时间列: ").append(metric.getDefaultTimeCol());
            }
            sb.append('\n');
        }
    }

    /** 把"本域还有哪些指标"补进 prompt。 */
    private void appendMetricIndex(StringBuilder sb, PromptContextVO context) {
        List<MetaMetricEntity> all = context.getModel().getMetrics();
        if (all == null || all.isEmpty() || all.size() > MAX_METRIC_INDEX) {
            return;
        }
        List<String> recalled = context.getRecall().metricCodes();
        List<MetaMetricEntity> rest = new ArrayList<>();
        for (MetaMetricEntity metric : all) {
            if (!recalled.contains(metric.getCode())) {
                rest.add(metric);
            }
        }
        if (rest.isEmpty()) {
            return;
        }
        sb.append("\n【本域其他指标索引】\n")
                .append("问题需要的口径若在上面找不到，从这里挑 code（只挑，不能编造）。")
                .append("这些指标的表与字段本次没有展开，用它时只写 metric code，")
                .append("dimensions / filters 仍只能从「可用字段」里挑：\n");
        for (MetaMetricEntity metric : rest) {
            sb.append("- ").append(metric.getCode()).append(" | ").append(metric.getBizName());
            if (metric.getAliases() != null && !metric.getAliases().isEmpty()) {
                sb.append(" | 别名: ").append(String.join("/", metric.getAliases()));
            }
            sb.append('\n');
        }
    }

    /** 【可用字段】：按召回的表整表展开，再补上命中列。 */
    private void appendColumns(StringBuilder sb, PromptContextVO context) {
        RecallResultVO recall = context.getRecall();
        SemanticModelAggregate model = context.getModel();
        Map<String, List<MetaColumnEntity>> groups = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        boolean truncated = false;

        // 范围过宽时不展开：警告段已经承诺"没有完整字段清单"，这里再展开就是自相矛盾
        if (!recall.isScopeTooWide()) {
            int index = 0;
            for (String name : recall.getTables()) {
                List<MetaColumnEntity> askable = model.findTable(name)
                        .map(MetaTableEntity::askableColumns)
                        .orElse(List.of());
                // 第一张表永远展开：它是召回得分最高的那张，多给几张表的列不如把最相关的那张给全。
                if (index++ > 0 && seen.size() + askable.size() > MAX_PROMPT_COLUMNS) {
                    truncated = true;
                    break;
                }
                for (MetaColumnEntity column : askable) {
                    if (seen.add(column.qualifiedName())) {
                        groups.computeIfAbsent(column.getTableName(), key -> new ArrayList<>()).add(column);
                    }
                }
            }
        }
        // 命中列始终保留：它们是"这次问句要用的"直接证据，被预算裁掉等于回到旧行为。
        for (String qualified : recall.columnRefs()) {
            Optional<MetaColumnEntity> found = model.findColumn(qualified);
            if (found.isEmpty() || seen.contains(qualified)) {
                continue;
            }
            MetaColumnEntity column = found.get();
            MetaTableEntity owner = model.findTable(column.getTableName()).orElse(null);
            if (column.isAskable(owner) && seen.add(qualified)) {
                groups.computeIfAbsent(column.getTableName(), key -> new ArrayList<>()).add(column);
            }
        }
        // 指标默认时间列必须在清单里。
        if (model != null && model.getMetrics() != null) {
            for (MetaMetricEntity metric : model.getMetrics()) {
                if (!metric.hasDefaultTimeColumn()) {
                    continue;
                }
                for (String tableName : metric.getRequires()) {
                    if (!groups.containsKey(tableName)) {
                        continue;   // 只补"已经要用的表"，不为了时间列把整张表拉进来
                    }
                    MetaTableEntity table = model.findTable(tableName).orElse(null);
                    if (table == null) {
                        continue;
                    }
                    for (MetaColumnEntity column : table.getColumns()) {
                        if (!column.getName().equalsIgnoreCase(metric.getDefaultTimeCol())) {
                            continue;
                        }
                        if (seen.add(column.qualifiedName())) {
                            groups.computeIfAbsent(tableName, k -> new ArrayList<>()).add(column);
                        }
                    }
                }
            }
        }

        if (groups.isEmpty()) {
            // 留一个空标题会让模型以为"有字段但没显示"，整段不出现
            return;
        }

        sb.append("\n【可用字段】\n");
        if (truncated) {
            // 剪了就必须说：模型会把残缺清单当全集，遇到清单外的列直接拒答
            sb.append("（字段过多，只展开了前 ").append(groups.size())
                    .append(" 张表的字段，其余表的字段未列出）\n");
        }
        for (Map.Entry<String, List<MetaColumnEntity>> entry : groups.entrySet()) {
            sb.append(entry.getKey()).append("：\n");
            for (MetaColumnEntity column : entry.getValue()) {
                sb.append("- ").append(column.qualifiedName()).append(" | ")
                        .append(blankToDash(column.getBizName()));
                if (column.physicalType() != null) {
                    sb.append(" | 类型: ").append(column.physicalType());
                }
                if (column.getOptions() != null && !column.getOptions().isEmpty()) {
                    sb.append(" | 取值: ").append(String.join("/", column.getOptions().values()));
                }
                if (column.getDescription() != null && !column.getDescription().isBlank()) {
                    sb.append(" | ").append(column.getDescription());
                }
                sb.append('\n');
            }
        }
    }

    /** 拼一个结构示例，字段取自当前语义层里真实存在的对象。 */
    private String outputExample(PromptContextVO context) {
        SemanticModelAggregate model = context.getModel();
        MetaMetricEntity metric = context.getRecall().metricCodes().stream()
                .map(model::findMetric)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .findFirst()
                .orElseGet(() -> model.getMetrics().isEmpty() ? null : model.getMetrics().get(0));

        String dimension = null;
        if (metric != null) {
            for (String table : metric.getRequires()) {
                dimension = firstColumnOfRole(model, table, ColumnRoleEnumVO.DIM);
                if (dimension == null) {
                    dimension = firstColumnOfRole(model, table, ColumnRoleEnumVO.ENUM);
                }
                if (dimension != null) {
                    break;
                }
            }
        }
        if (dimension == null) {
            for (MetaTableEntity table : model.getTables()) {
                dimension = firstColumnOfRole(model, table.getName(), ColumnRoleEnumVO.DIM);
                if (dimension != null) {
                    break;
                }
            }
        }
        String time = metric == null ? null : metric.getDefaultTimeCol();
        if (time == null) {
            time = firstTimeColumn(model);
        }

        StringJoiner joiner = new StringJoiner(",\n", "{\n", "\n}\n");
        joiner.add("  \"metric\": \"" + (metric == null ? "指标code" : metric.getCode()) + "\"");
        joiner.add("  \"dimensions\": " + (dimension == null
                ? "[]" : "[{\"field\":\"" + dimension + "\",\"grain\":null}]"));
        joiner.add("  \"filters\": []");
        joiner.add("  \"timeRange\": " + (time == null ? "null"
                : "{\"field\":\"" + time + "\",\"from\":\"2026-01-01\",\"to\":\"2026-12-31\"}"));
        joiner.add("  \"orderBy\": \"DESC\"");
        // 示例里不能写具体数字：模型会把示例当规范照抄。
        joiner.add("  \"limit\": null");
        return joiner.toString();
    }

    /** 示例里挑一个角色匹配的列。 */
    private String firstColumnOfRole(SemanticModelAggregate model, String tableName,
                                     ColumnRoleEnumVO role) {
        return model.findTable(tableName)
                .flatMap(table -> table.askableColumns().stream()
                        .filter(column -> role == column.getRole())
                        .map(MetaColumnEntity::qualifiedName)
                        .findFirst())
                .orElse(null);
    }

    private String firstTimeColumn(SemanticModelAggregate model) {
        for (MetaTableEntity table : model.getTables()) {
            for (MetaColumnEntity column : table.askableColumns()) {
                if (ColumnRoleEnumVO.TIME == column.getRole()) {
                    return column.qualifiedName();
                }
            }
        }
        return null;
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    /** 绝对规则。 */
    /** SPLIT 布局下系统段的收尾提示。 */
    private static final String SPLIT_HINT = """
            \n【数据说明】本域可用的表、指标、指标索引、可用字段与输出示例，都随问题一起给出。\n\
            只允许使用那里列出的对象，规则 2 的"禁止编造"照旧。\n
            """;

    private static final String RULES = """
            【规则】
            1. 只输出一个 JSON 对象，禁止 Markdown 代码块与任何解释文字。
            2. 只能用下方列出的指标与字段，禁止编造。metric 填指标 code；\
            dimensions / filters 的 field 填「表名.列名」全限定名。\
            **字段名必须逐字照抄清单**：禁止缩写、改成更通用的名字、或用同义词替代。\
            清单里写的是 category_name 就只能写 category_name，写成 name / category 一律判为不存在；\
            同理 customer_level 不能写成 customer_type。清单里没有的字段就是不存在，按规则 5 拒答。
            3. filters 的取值写业务原文（如「制造业」），禁止自己转成编码（如 C1）——转码由系统做。
            4. JSON 里不得出现任何 SQL 片段。用户没提时间范围时 timeRange 必须为 null。
            5. **答不了就拒答**：所需指标或表不在清单里（如退款率、库存周转率、供应商采购额），\
            或要求修改/删除数据时，只输出 {"unsupported":"具体原因"}。\
            绝不挑一个相近指标凑答案：给出看似合理的错数，比明确拒答危害大得多。
            6. 分组维度只能挑名称/属性列（ID 与外键已从可用字段里剔除，不要凭经验编造 *_id）；\
            维度可以在别的表，直接写那张表的列，JOIN 由系统按外键图推导——你不选表、也不写 JOIN。\
            **一张表同时有「编码」列和「名称」列时只选名称列**（category_name 而非 category_code、\
            customer_name 而非 customer_code）：编码对用户不可读。\
            用户没有要求的列**一律不要加**：问「各分类的库存金额」就只给分类名 + 库存金额两列，\
            不要顺手带上分类编码、层级、物料数——列多了用户反而看不到重点，\
            而且同一句问两次给出不同的列会让人以为系统不稳定。
            7. 只要取值、不要统计时 metric 必须为 null 或省略，只给 dimensions\
            （「有哪些 X」「X 的名单」「列一下 Z」）；但问句一旦出现统计口径\
            （多少、数量、金额、笔数、客单价、占比、排名、最高…）就必须给 metric，\
            绝不能为了跑通退化成列表。
            8. 一次看多个指标用 metrics 数组（与 metric 二选一，都给时以 metrics 为准），\
            各项统计粒度必须相同：订单总额 + 订单量可以；订单总额 + 商品销量不行\
            （销量按明细行算，混在一起会被重复累加，系统会拒绝）。粒度不同就拆成两次问。
            9. 占比/累计/环比/同比别拒答也别只给原值，在 metrics 里加一项：\
            {"code":"派生列名","post":{"op":"RATIO_TO_TOTAL|CUMULATIVE|MOM|YOY","of":"源指标code"}}，\
            源指标也要写进 metrics（用户要能核对原值），列名建议带 _share/_cum/_mom/_yoy。\
            必须有分组维度，累计/环比/同比还要有带 grain 的时间维度，否则按规则 5 拒答。
            10. 跨粒度比值（分子分母来自粒度不同的两张表）用复合查询：\
            {"plans":[{计划1},{计划2}],"combine":{"op":"DIV","numerator":0,"denominator":1,"name":"列名"}}，\
            每个计划恰好一个指标、两边分组维度必须相同，子计划不带 post。\
            退款率/复购率/转化率走这条；三个以上计划或留存/漏斗类拒答。
            11. **「前 N 个 X」「Top N 的 X」「哪个 X 最多/最高」，X 是分组维度**：\
            必须把 X 的名称列写进 dimensions、N 写进 limit，orderBy 写 DESC/ASC。\
            只写 metric + limit、dimensions 留空，返回的是一行总数却被当成排行——那是错答案。\
            **没有"前 N / 排名 / 最多 / 最少"就不要写 limit**：\
            问「各地区的订单数」这种全量分组，limit 必须为 null，由系统加安全上限。\
            随手写一个 limit=20 会把分组结果**静默截断**：21 个地区只回 20 个，\
            答案还写着"共 20 组"，用户没有任何办法发现少了一组。\
            12. 时间端点写 YYYY-MM-DD。要一整月或一整年就写 YYYY-MM / YYYY，\
            由系统取该周期的首末日，不要自己推算 28/29/30/31 —— \
            平年写成 2026-02-29 这类不存在的日期会被夹到月末，与你本意可能差一天。
            13. **周期语义的指标必须带时间范围**（2026-12-10 补）：\
            指标名或别名里含「月」「日」「MRR/ARR/DAU/MAU/月活」这类周期字样的，\
            它的数值天然属于"某一个周期"，把多个周期加在一起就不再是那个指标了。\
            用户没说周期时，用该指标「默认时间列」的**最新一个周期**，不要留 null 全表求和。\
            例：「MRR 最高的前 5 个客户」→ 按默认时间列取最近一个月，再按客户分组排序。\
            用户明确说"累计/全年/总共"时按用户说的来。
            14. **度量词必须能在指标名或别名里找到对应**（2026-12-10 补）：\
            用户问的度量（销售额、折扣金额、退货金额…）如果在本域指标清单里既不是某个指标的\
            业务名、也不在任何指标的别名里，说明这个域**没有定义这个口径**，\
            必须按规则 5 输出 {"unsupported":"本域未定义 XX 指标"}，由系统改走自由 SQL 兜底。\
            禁止把问句里的度量词换成另一个指标的名字（问「折扣金额」却用「订单数」的表达式）：\
            那种回答会带着错误的中文表头（写着"折扣金额"、值是订单数），\
            用户核对不出来，是比拒答严重得多的错误。\
            **量纲也必须一致**：问「数/笔/单/个」不能给金额类指标，反之亦然 ——\
            "账单数"不是"账单收入"，"客单价"不是"销售额"。\
            这类错误在结果里完全看不出来（表头对、数字是另一种口径），最容易蒙混过验收。\
            非周期指标（销售额、订单数、库存金额）不受这条约束，仍按规则 4 处理。

            【输出结构】
            grain 可选 DAY/WEEK/MONTH/QUARTER/YEAR，只有时间字段可带 grain。
            op 可选 EQ/NE/IN/NOT_IN/GT/GTE/LT/LTE/LIKE/BETWEEN/IS_NULL/IS_NOT_NULL。
            多个指标时把 metric 换成 metrics 数组（[{"code":…},…]），其余字段不变。
            按数值区间分组：dimensions 里写 {"field":"表.列","bucket":[50000,100000]}\
            （只用于金额/数量这类数值列，边界必须递增）。
            筛选统计值：having:[{"field":"指标code","op":"GT","values":["1000000"]}]，\
            阈值必须是数字，且必须同时有分组维度。
            同粒度比值（每笔均价、人均消费）：在 metrics 里再加一项 \
            {"code":"aov","ratioOf":["分子code","分母code"]}，分子分母必须都已写在 metrics 里。\
            粒度不同的比值改用 plans + combine（见规则 10）。

            """;
}
