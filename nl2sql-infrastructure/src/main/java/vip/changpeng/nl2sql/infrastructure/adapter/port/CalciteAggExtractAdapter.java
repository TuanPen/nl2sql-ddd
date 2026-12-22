package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlBasicCall;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlLiteral;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.meta.adapter.port.IAggExtractPort;
import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 基于 Apache Calcite 的聚合结构抽取。 */
@Component
public class CalciteAggExtractAdapter implements IAggExtractPort {

    private static final Logger log = LoggerFactory.getLogger(CalciteAggExtractAdapter.class);

    /** 只有这五个算度量聚合；其余函数（ROUND/COALESCE…）是表达式的一部分，不是指标 */
    private static final Set<String> AGG_FUNCTIONS = Set.of("SUM", "COUNT", "AVG", "MIN", "MAX");

    /** 命名占位符 :p0 换成 ?，Calcite 的 parser 不认前者 */
    private static final Pattern NAMED_PARAM = Pattern.compile(":p\\d+");

    /** 标识符里不该带的字符；命中的表达式放弃挖掘，不冒险写进语义层 */
    private static final Pattern UNSAFE = Pattern.compile("[`\"\\[\\]]");

    @Override
    public AggSampleVO extract(String sql) {
        if (sql == null || sql.isBlank()) {
            return null;
        }
        SqlNode root = parse(sql);
        if (root == null) {
            return null;
        }
        SqlSelect main = mainSelect(root);
        if (main == null) {
            return null;
        }

        Map<String, String> aliases = new LinkedHashMap<>();
        List<String> tables = new ArrayList<>();
        collectTables(main.getFrom(), aliases, tables);

        List<String> aggregations = new ArrayList<>();
        for (SqlNode item : selectListOf(main)) {
            SqlNode target = pickAggregate(stripAlias(item));
            if (target == null) {
                continue;
            }
            String rendered = render(target, aliases, tables);
            if (rendered != null && !rendered.isBlank()) {
                aggregations.add(rendered);
            }
        }
        if (aggregations.isEmpty()) {
            return null;
        }

        Set<String> groupBy = new LinkedHashSet<>();
        SqlNodeList group = main.getGroup();
        if (group != null) {
            for (SqlNode node : group) {
                String column = lastPart(stripAlias(node));
                if (column != null) {
                    groupBy.add(column);
                }
            }
        }

        Set<String> filters = new LinkedHashSet<>();
        collectColumns(main.getWhere(), filters);
        collectColumns(main.getHaving(), filters);

        return AggSampleVO.builder()
                .aggregations(aggregations)
                .groupByColumns(new ArrayList<>(groupBy))
                .tables(tables)
                .filterColumns(new ArrayList<>(filters))
                .build();
    }

    // 解析

    private SqlNode parse(String sql) {
        String cleaned = NAMED_PARAM.matcher(sql.trim()).replaceAll("?");
        while (cleaned.endsWith(";")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        for (Lex lex : List.of(Lex.MYSQL_ANSI, Lex.MYSQL)) {
            try {
                return SqlParser.create(cleaned,
                        SqlParser.config().withLex(lex).withCaseSensitive(false)
                                .withConformance(SqlConformanceEnum.LENIENT)).parseQuery();
            } catch (Exception ignored) {
                // 换一个 Lex 再试；两个都失败才认定解析不了
            }
        }
        log.debug("指标挖掘跳过一条无法解析的 SQL（前 120 字符）: {}",
                sql.length() > 120 ? sql.substring(0, 120) : sql);
        return null;
    }

    private SqlSelect mainSelect(SqlNode root) {
        if (root instanceof SqlSelect select) {
            return select;
        }
        if (root instanceof SqlOrderBy orderBy) {
            return mainSelect(orderBy.query);
        }
        return null;
    }

    private List<SqlNode> selectListOf(SqlSelect select) {
        SqlNodeList list = select.getSelectList();
        List<SqlNode> out = new ArrayList<>();
        if (list != null) {
            list.forEach(out::add);
        }
        return out;
    }

    /** 去掉 expr AS alias 的外壳 */
    private SqlNode stripAlias(SqlNode node) {
        if (node instanceof SqlCall call && call.getKind() == SqlKind.AS && call.operandCount() == 2) {
            return call.operand(0);
        }
        return node;
    }

    private boolean isAggregate(SqlNode node) {
        if (!(node instanceof SqlCall call) || call.getKind() != SqlKind.OTHER_FUNCTION) {
            return false;
        }
        return AGG_FUNCTIONS.contains(call.getOperator().getName().toUpperCase(Locale.ROOT));
    }

    /** 从一个 SELECT 项里挑出"它代表的那个聚合"。 */
    private SqlNode pickAggregate(SqlNode node) {
        if (node == null) {
            return null;
        }
        if (isAggregate(node)) {
            return node;
        }
        List<SqlNode> found = new ArrayList<>();
        collectAggregates(node, found);
        return found.size() == 1 ? found.get(0) : null;
    }

    private void collectAggregates(SqlNode node, List<SqlNode> out) {
        if (node == null) {
            return;
        }
        if (isAggregate(node)) {
            out.add(node);
            return;
        }
        if (node instanceof SqlNodeList list) {
            list.forEach(item -> collectAggregates(item, out));
            return;
        }
        if (node instanceof SqlCall call) {
            for (SqlNode operand : call.getOperandList()) {
                collectAggregates(operand, out);
            }
        }
    }

    // 渲染

    /** 把一个表达式节点渲染回文本。 */
    private String render(SqlNode node, Map<String, String> aliases, List<String> tables) {
        if (node == null) {
            return null;
        }
        if (node instanceof SqlIdentifier id) {
            return renderIdentifier(id, aliases, tables);
        }
        if (node instanceof SqlLiteral literal) {
            return literal.toValue() == null ? null : literal.toValue().toString();
        }
        if (node instanceof SqlCall call) {
            // COUNT(DISTINCT x) 的 DISTINCT 存在函数的量词上，不在操作数里。
            String quantifier = quantifierOf(call);
            String name = call.getOperator().getName();
            List<String> parts = new ArrayList<>();
            for (SqlNode operand : call.getOperandList()) {
                String one = render(operand, aliases, tables);
                if (one == null) {
                    return null;
                }
                parts.add(one);
            }
            if (call.getKind() == SqlKind.OTHER_FUNCTION) {
                return name + "(" + quantifier + String.join(", ", parts) + ")";
            }
            // 算术运算：运算符与操作数交替出现，拼成不带括号的串（归一化只看文本，括号会造成同义不同串）
            StringBuilder sb = new StringBuilder();
            for (String one : parts) {
                sb.append(one).append(" ");
            }
            return sb.toString().trim();
        }
        return null;
    }

    /** 标识符渲染：还原表别名，保留 schema 前缀。 */
    private String renderIdentifier(SqlIdentifier id, Map<String, String> aliases, List<String> tables) {
        if (id.isStar()) {
            return "*";
        }
        List<String> names = id.names;
        if (names.isEmpty()) {
            return null;
        }
        String joined = String.join(".", names);
        if (UNSAFE.matcher(joined).find()) {
            return null;
        }
        if (names.size() == 1) {
            return names.get(0);
        }
        String head = names.get(0);
        String realTable = aliases.get(head.toLowerCase(Locale.ROOT));
        List<String> rest = names.subList(1, names.size());
        if (realTable != null) {
            return realTable + "." + String.join(".", rest);
        }
        // 三段标识符（schema.表.列）的前缀本身就是表名，必须认下来——只比首段会误杀
        for (int k = names.size() - 1; k >= 1; k--) {
            String prefix = String.join(".", names.subList(0, k)).toLowerCase(Locale.ROOT);
            if (containsTable(tables, prefix)) {
                return joined;
            }
        }
        return isKnownTableHead(head, tables) ? joined : null;
    }

    private boolean containsTable(List<String> tables, String lowerName) {
        return tables.stream().anyMatch(table -> table.toLowerCase(Locale.ROOT).equals(lowerName));
    }

    /** 首段是否是某张已知表的末段：sales_order 认得 biz_demo.sales_order */
    /** 首段是否是某张已知表的末段：sales_order 认得 biz_demo.sales_order */
    private boolean isKnownTableHead(String head, List<String> tables) {
        String target = head.toLowerCase(Locale.ROOT);
        for (String table : tables) {
            String lower = table.toLowerCase(Locale.ROOT);
            int dot = lower.lastIndexOf('.');
            if ((dot >= 0 ? lower.substring(dot + 1) : lower).equals(target)) {
                return true;
            }
        }
        return false;
    }

    /** 聚合函数的量词（DISTINCT / ALL）。 */
    private String quantifierOf(SqlCall call) {
        if (!(call instanceof SqlBasicCall basic)) {
            return "";
        }
        SqlLiteral quantifier = basic.getFunctionQuantifier();
        if (quantifier == null || quantifier.toValue() == null) {
            return "";
        }
        return quantifier.toValue() + " ";
    }

    // 表与列

    /** 收集 FROM 里的真实表名与别名映射。 */
    private void collectTables(SqlNode from, Map<String, String> aliases, List<String> tables) {
        if (from == null) {
            return;
        }
        if (from instanceof SqlJoin join) {
            collectTables(join.getLeft(), aliases, tables);
            collectTables(join.getRight(), aliases, tables);
            return;
        }
        if (from instanceof SqlNodeList list) {
            list.forEach(item -> collectTables(item, aliases, tables));
            return;
        }
        if (from instanceof SqlIdentifier id) {
            if (!id.isStar() && !id.names.isEmpty()) {
                addTable(String.join(".", id.names), tables);
            }
            return;
        }
        if (from instanceof SqlCall call) {
            if (call.getKind() == SqlKind.AS && call.operandCount() == 2) {
                SqlNode base = call.operand(0);
                SqlNode aliasNode = call.operand(1);
                String real = base instanceof SqlIdentifier id && !id.names.isEmpty()
                        ? String.join(".", id.names) : null;
                if (real != null) {
                    addTable(real, tables);
                    if (aliasNode instanceof SqlIdentifier alias && !alias.names.isEmpty()) {
                        aliases.put(alias.names.get(0).toLowerCase(Locale.ROOT), real);
                    }
                } else {
                    collectTables(base, aliases, tables);
                }
                return;
            }
            for (SqlNode operand : call.getOperandList()) {
                collectTables(operand, aliases, tables);
            }
            return;
        }
        // 子查询：表名由内层 FROM 提供，这里继续下钻
        if (from instanceof SqlSelect sub) {
            collectTables(sub.getFrom(), aliases, tables);
        }
    }

    private void addTable(String name, List<String> tables) {
        if (!tables.contains(name)) {
            tables.add(name);
        }
    }

    /** WHERE / HAVING 里出现过的列名（只取最后一段） */
    private void collectColumns(SqlNode node, Set<String> out) {
        if (node == null) {
            return;
        }
        if (node instanceof SqlIdentifier id) {
            if (!id.isStar() && !id.names.isEmpty()) {
                out.add(id.names.get(id.names.size() - 1));
            }
            return;
        }
        if (node instanceof SqlNodeList list) {
            list.forEach(item -> collectColumns(item, out));
            return;
        }
        if (node instanceof SqlCall call) {
            for (SqlNode operand : call.getOperandList()) {
                collectColumns(operand, out);
            }
        }
    }

    private String lastPart(SqlNode node) {
        if (node instanceof SqlIdentifier id && !id.names.isEmpty()) {
            return id.names.get(id.names.size() - 1);
        }
        return null;
    }
}
