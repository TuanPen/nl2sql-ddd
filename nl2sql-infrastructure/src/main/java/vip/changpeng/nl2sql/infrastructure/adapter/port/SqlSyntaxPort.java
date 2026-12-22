package vip.changpeng.nl2sql.infrastructure.adapter.port;

import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.parser.SqlParser;
import org.springframework.stereotype.Component;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.ISqlSyntaxPort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlAstSummaryVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** 基于 Apache Calcite 的 SQL 解析器适配。 */
@Component
public class SqlSyntaxPort implements ISqlSyntaxPort {

    /** 命名占位符（:p0、:p1…）。 */
    private static final Pattern NAMED_PARAM = Pattern.compile(":p\\d+");

    /** 只读语句的顶层类型 */
    private static final Set<SqlKind> READ_ONLY_KINDS = Set.of(SqlKind.SELECT, SqlKind.ORDER_BY, SqlKind.UNION);

    @Override
    public String sanitize(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(), "SQL 为空", "只允许单条 SELECT 查询");
        }
        String cleaned = sql.trim();
        // 尾部分号会让 parser 直接报错，也会让追加的 LIMIT 变成第二条语句
        while (cleaned.endsWith(";")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        return cleaned;
    }

    @Override
    public SqlAstSummaryVO inspect(String sql, SqlDialectEnumVO dialect) {
        String cleaned = sanitize(sql);
        SqlNode root;
        try {
            root = SqlParser.create(NAMED_PARAM.matcher(cleaned).replaceAll("?"), parserConfig(dialect)).parseQuery();
        } catch (Exception e) {
            // SqlParseException 是受检异常，且解析失败的原因很多（多语句、非法 DML、语法错）。
            throw new AppException(ResponseCode.PARAM_INVALID.getCode(),
                    "SQL 解析失败（可能包含多条语句或非法语法）: " + e.getMessage(),
                    "只允许单条 SELECT 查询");
        }

        Ctx ctx = new Ctx();
        walk(root, ctx);

        Set<String> mainTables = new LinkedHashSet<>();
        SqlNode from = fromOf(root);
        if (from != null) {
            collectTables(from, mainTables);
        }

        Set<String> allTables = new LinkedHashSet<>(mainTables);
        for (SqlSelect select : ctx.selects) {
            collectTables(select.getFrom(), allTables);
        }

        return SqlAstSummaryVO.builder()
                .kind(root.getKind().name())
                .readOnly(READ_ONLY_KINDS.contains(root.getKind()))
                .mainTables(mainTables)
                .allTables(allTables)
                .columnRefs(ctx.columns)
                .aliases(ctx.aliases)
                .functions(ctx.functions)
                .selectDepth(selectDepth(root))
                .hasFetch(hasFetch(root))
                .hasOffset(hasOffset(root))
                .mainQueryLocated(from != null)
                .build();
    }

    /** 解析配置：方言决定 Lex。 */
    private SqlParser.Config parserConfig(SqlDialectEnumVO dialect) {
        Lex lex = SqlDialectEnumVO.MYSQL == dialect ? Lex.MYSQL : Lex.MYSQL_ANSI;
        return SqlParser.config().withLex(lex).withCaseSensitive(false).withConformance(
                org.apache.calcite.sql.validate.SqlConformanceEnum.LENIENT);
    }

    // AST 遍历

    /** 一次遍历的收集结果：列引用、别名、函数名、子查询分开存，校验规则也分开。 */
    private static final class Ctx {

        private final Set<String> columns = new LinkedHashSet<>();

        /** 表别名 + 列别名：它们不是列，不能拿去做列白名单校验 */
        private final Set<String> aliases = new LinkedHashSet<>();

        private final Set<String> functions = new LinkedHashSet<>();

        private final List<SqlSelect> selects = new ArrayList<>();
    }

    /** 遍历 AST 收集信息。 */
    private void walk(SqlNode node, Ctx ctx) {
        if (node == null) {
            return;
        }
        if (node instanceof SqlIdentifier id) {
            // COUNT(*) / SELECT t.*：星号不是列
            if (!id.isStar() && !"*".equals(lastPart(id))) {
                ctx.columns.add(lastPart(id));
            }
            return;
        }
        if (node instanceof SqlNodeList list) {
            for (SqlNode item : list) {
                walk(item, ctx);
            }
            return;
        }
        if (node instanceof SqlSelect select) {
            ctx.selects.add(select);
            walk(select.getSelectList(), ctx);
            walk(select.getFrom(), ctx);
            walk(select.getWhere(), ctx);
            walk(select.getGroup(), ctx);
            walk(select.getHaving(), ctx);
            walk(select.getQualify(), ctx);
            walkAny(select.getOrderList(), ctx);
            return;
        }
        if (node instanceof SqlJoin join) {
            walk(join.getLeft(), ctx);
            walk(join.getRight(), ctx);
            walk(join.getCondition(), ctx);
            return;
        }
        if (node instanceof SqlOrderBy orderBy) {
            walk(orderBy.query, ctx);
            walk(orderBy.orderList, ctx);
            walk(orderBy.offset, ctx);
            walk(orderBy.fetch, ctx);
            return;
        }
        if (node instanceof SqlCall call) {
            // AS 的右操作数既是表别名也是列别名：记进别名集合，不当作列引用
            if (call.getKind() == SqlKind.AS && call.operandCount() == 2) {
                SqlNode aliasNode = call.operand(1);
                if (aliasNode instanceof SqlIdentifier alias) {
                    ctx.aliases.add(lastPart(alias).toLowerCase(Locale.ROOT));
                }
                walk(call.operand(0), ctx);
                return;
            }
            // ★ 解析期所有函数调用都是 OTHER_FUNCTION（连 SUM 也一样），见 SqlGuardConstants 注释
            if (call.getKind() == SqlKind.OTHER_FUNCTION) {
                ctx.functions.add(call.getOperator().getName().toUpperCase(Locale.ROOT));
            }
            for (SqlNode operand : call.getOperandList()) {
                walk(operand, ctx);
            }
        }
    }

    /** SqlSelect.getOrderList() 在各版本里的返回类型不一致，这里统一兜住。 */
    private void walkAny(Object nodeOrList, Ctx ctx) {
        if (nodeOrList instanceof SqlNode node) {
            walk(node, ctx);
            return;
        }
        if (nodeOrList instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof SqlNode node) {
                    walk(node, ctx);
                }
            }
        }
    }

    /** SELECT 的嵌套层数。 */
    private int selectDepth(SqlNode node) {
        if (node == null) {
            return 0;
        }
        if (node instanceof SqlSelect select) {
            int inner = Math.max(selectDepth(select.getFrom()), selectDepth(select.getWhere()));
            inner = Math.max(inner, selectDepth(select.getGroup()));
            inner = Math.max(inner, selectDepth(select.getHaving()));
            inner = Math.max(inner, selectDepth(select.getSelectList()));
            inner = Math.max(inner, depthAny(select.getOrderList()));
            return 1 + inner;
        }
        if (node instanceof SqlOrderBy orderBy) {
            int depth = Math.max(selectDepth(orderBy.query), selectDepth(orderBy.orderList));
            depth = Math.max(depth, selectDepth(orderBy.offset));
            return Math.max(depth, selectDepth(orderBy.fetch));
        }
        if (node instanceof SqlJoin join) {
            int depth = Math.max(selectDepth(join.getLeft()), selectDepth(join.getRight()));
            return Math.max(depth, selectDepth(join.getCondition()));
        }
        if (node instanceof SqlNodeList list) {
            int depth = 0;
            for (SqlNode item : list) {
                depth = Math.max(depth, selectDepth(item));
            }
            return depth;
        }
        if (node instanceof SqlCall call) {
            int depth = 0;
            for (SqlNode operand : call.getOperandList()) {
                depth = Math.max(depth, selectDepth(operand));
            }
            return depth;
        }
        return 0;
    }

    private int depthAny(Object nodeOrList) {
        if (nodeOrList instanceof SqlNode node) {
            return selectDepth(node);
        }
        if (nodeOrList instanceof List<?> list) {
            int depth = 0;
            for (Object item : list) {
                if (item instanceof SqlNode node) {
                    depth = Math.max(depth, selectDepth(node));
                }
            }
            return depth;
        }
        return 0;
    }

    // AST 分派

    /** 取主查询的 FROM；ORDER BY / OFFSET / FETCH 都可能在 SqlOrderBy 里包一层 */
    private SqlNode fromOf(SqlNode root) {
        if (root instanceof SqlSelect select) {
            return select.getFrom();
        }
        if (root instanceof SqlOrderBy orderBy) {
            return fromOf(orderBy.query);
        }
        return null;
    }

    /** Calcite 把 LIMIT 解析进 SqlOrderBy.fetch 而不是 SqlSelect.fetch。 */
    private boolean hasFetch(SqlNode node) {
        if (node instanceof SqlSelect select) {
            return select.getFetch() != null;
        }
        if (node instanceof SqlOrderBy orderBy) {
            return orderBy.fetch != null || hasFetch(orderBy.query);
        }
        return false;
    }

    private boolean hasOffset(SqlNode node) {
        if (node instanceof SqlSelect select) {
            return select.getOffset() != null;
        }
        if (node instanceof SqlOrderBy orderBy) {
            return orderBy.offset != null || hasOffset(orderBy.query);
        }
        return false;
    }

    // 表名提取

    private void collectTables(SqlNode from, Set<String> out) {
        if (from == null) {
            return;
        }
        if (from instanceof SqlJoin join) {
            collectTables(join.getLeft(), out);
            collectTables(join.getRight(), out);
            return;
        }
        if (from instanceof SqlSelect sub) {
            collectTables(sub.getFrom(), out);
            return;
        }
        if (from instanceof SqlOrderBy orderBy) {
            collectTables(orderBy.query, out);
            return;
        }
        if (from instanceof SqlNodeList list) {
            list.forEach(item -> collectTables(item, out));
            return;
        }
        if (from instanceof SqlCall call) {
            // 别名：t_order AS o
            if (call.getOperator().getKind() == SqlKind.AS) {
                collectTables(call.operand(0), out);
                return;
            }
            List<SqlNode> operands = call.getOperandList();
            if (operands != null) {
                operands.forEach(item -> collectTables(item, out));
            }
            return;
        }
        if (from instanceof SqlIdentifier id) {
            // 支持 schema.table 形式，取最后一段
            List<String> names = id.names;
            if (!names.isEmpty()) {
                out.add(names.get(names.size() - 1));
            }
        }
    }

    private String lastPart(SqlIdentifier id) {
        List<String> names = id.names;
        return names.isEmpty() ? "" : names.get(names.size() - 1);
    }
}
