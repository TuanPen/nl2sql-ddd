package vip.changpeng.nl2sql.domain.sqlgen.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.ISqlSyntaxPort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlAstSummaryVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlGuardPolicyVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlGuardService;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.ISqlDialect;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.SqlDialectFactory;
import vip.changpeng.nl2sql.types.enums.ResponseCode;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vip.changpeng.nl2sql.types.common.Identifiers;

/** SQL 安全网关实现。 */
@Service
public class SqlGuardServiceImpl implements ISqlGuardService {

    private static final Logger log = LoggerFactory.getLogger(SqlGuardServiceImpl.class);

    private final ISqlSyntaxPort syntaxPort;
    private final SqlDialectFactory dialectFactory;

    public SqlGuardServiceImpl(ISqlSyntaxPort syntaxPort, SqlDialectFactory dialectFactory) {
        this.syntaxPort = syntaxPort;
        this.dialectFactory = dialectFactory;
    }

    @Override
    public String check(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect,
                        SqlGuardPolicyVO policy) {
        SqlGuardPolicyVO effective = policy == null ? SqlGuardPolicyVO.defaults() : policy;
        String cleaned = syntaxPort.sanitize(sql);
        SqlAstSummaryVO ast = syntaxPort.inspect(cleaned, dialect);

        assertReadOnly(ast);
        Set<String> tables = mainTables(ast);
        assertTablesAllowed(tables, model);
        return appendLimit(cleaned, ast, effective);
    }

    @Override
    public String checkFreeform(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect,
                                SqlGuardPolicyVO policy) {
        SqlGuardPolicyVO effective = policy == null ? SqlGuardPolicyVO.defaults() : policy;

        // 长度先于解析：模型塞一个 200 KB 的 IN 列表时，连 parser 都不该去碰它
        String trimmed = sql == null ? "" : sql.trim();
        if (trimmed.length() > effective.effectiveMaxSqlLength()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：SQL 过长（" + trimmed.length() + " 字符）",
                    "请用聚合与分组表达，不要把大段取值列表拼进 SQL");
        }

        String cleaned = syntaxPort.sanitize(trimmed);
        SqlAstSummaryVO ast = syntaxPort.inspect(cleaned, dialect);

        assertReadOnly(ast);

        // 子查询可以藏在 SELECT 列表、WHERE、HAVING 里，只查主查询的 FROM 会漏表
        Set<String> tables = mainTables(ast);
        tables.addAll(ast.getAllTables());
        assertTablesAllowed(tables, model);

        if (ast.getSelectDepth() > effective.effectiveMaxDepth()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：子查询嵌套 " + ast.getSelectDepth() + " 层，超过上限 "
                            + effective.effectiveMaxDepth(),
                    "请把多层嵌套改写为一次聚合，或拆成两次提问");
        }

        assertColumns(ast, tables, model, effective);
        assertFunctions(ast, dialect, effective);

        log.debug("通道 B 网关通过: tables={} columns={} functions={} depth={}",
                tables, ast.getColumnRefs().size(), ast.getFunctions(), ast.getSelectDepth());
        return appendLimit(cleaned, ast, effective);
    }

    // 只读与表

    private void assertReadOnly(SqlAstSummaryVO ast) {
        if (!ast.isReadOnly()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：只允许只读查询，实际为 " + ast.getKind(),
                    "只允许单条 SELECT 查询");
        }
    }

    /** 主查询的表清单。 */
    private Set<String> mainTables(SqlAstSummaryVO ast) {
        if (!ast.isMainQueryLocated()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：无法定位 SELECT 主查询", "只允许单条 SELECT 查询");
        }
        if (ast.getMainTables() == null || ast.getMainTables().isEmpty()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：未识别到任何数据表", (String) null);
        }
        return new LinkedHashSet<>(ast.getMainTables());
    }

    private void assertTablesAllowed(Set<String> tables, SemanticModelAggregate model) {
        Set<String> allowed = allowedTables(model);
        for (String table : tables) {
            if (allowed.contains(lower(table))) {
                continue;
            }
            // 通道 B 的 SQL 由模型自己写，它常省略 schema 前缀（写 sales_order）， 而登记名是 biz_demo.sales_order。
            String bare = Identifiers.columnPart(table);
            long matches = allowed.stream()
                    .filter(name -> name.equals(bare) || name.endsWith("." + bare))
                    .count();
            if (matches != 1) {
                throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                        "拒绝执行：表 " + table + " 不在授权清单内",
                        "可用表: " + allowed);
            }
        }
    }

    /** 可检索且不敏感的表（小写） */
    private Set<String> allowedTables(SemanticModelAggregate model) {
        Set<String> names = new LinkedHashSet<>();
        if (model == null) {
            return names;
        }
        model.retrievableTables().stream()
                .map(MetaTableEntity::getName)
                .filter(name -> name != null)
                .forEach(name -> names.add(lower(name)));
        return names;
    }

    // 列与函数

    /** 列级白名单。 */
    private void assertColumns(SqlAstSummaryVO ast, Set<String> tables, SemanticModelAggregate model,
                               SqlGuardPolicyVO policy) {
        Set<String> allowed = allowedColumns(model);
        Set<String> tableNames = new LinkedHashSet<>();
        tables.forEach(table -> tableNames.add(lower(table)));

        for (String ref : ast.getColumnRefs()) {
            String name = lower(ref);
            if (policy.nonColumn(name)
                    || tableNames.contains(name)
                    || ast.getAliases().contains(name)
                    || allowed.contains(name)) {
                continue;
            }
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：列 " + name + " 不在授权清单内",
                    "只能使用元数据里已登记、且可查询的列");
        }
    }

    private Set<String> allowedColumns(SemanticModelAggregate model) {
        Set<String> names = new LinkedHashSet<>();
        if (model == null) {
            return names;
        }
        for (MetaTableEntity table : model.retrievableTables()) {
            for (MetaColumnEntity column : table.getColumns()) {
                if (column.getName() != null && !Boolean.FALSE.equals(column.getQueryable())) {
                    names.add(lower(column.getName()));
                }
            }
        }
        return names;
    }

    /** 函数白名单 + 方言存在性。 */
    private void assertFunctions(SqlAstSummaryVO ast, SqlDialectEnumVO dialect, SqlGuardPolicyVO policy) {
        if (ast.getFunctions() == null || ast.getFunctions().isEmpty()) {
            return;
        }
        ISqlDialect dialectImpl = dialectFactory.of(dialect);
        Map<String, String> unsupported = dialectImpl.unsupportedFunctions();

        for (String function : ast.getFunctions()) {
            if (!policy.functionAllowed(function)) {
                throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                        "拒绝执行：函数 " + function + " 不在白名单内",
                        "只允许聚合、数学、字符串、日期与窗口函数");
            }
            String fix = unsupported.get(function);
            if (fix != null) {
                throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                        "拒绝执行：函数 " + function + " 在 " + dialectImpl.displayName() + " 上不存在",
                        fix);
            }
        }
    }

    // 行数上限

    /** 追加行数上限。 */
    private String appendLimit(String cleaned, SqlAstSummaryVO ast, SqlGuardPolicyVO policy) {
        if (ast.isHasFetch()) {
            return cleaned;
        }
        if (ast.isHasOffset()) {
            throw new AppException(ResponseCode.FORBIDDEN.getCode(),
                    "拒绝执行：SQL 含 OFFSET 但缺少行数上限",
                    "请显式声明 LIMIT，或去掉 OFFSET");
        }
        int limit = policy.effectiveRowLimit();
        log.debug("网关通过: tables={} 未声明上限，追加 LIMIT {}", ast.getAllTables(), limit);
        return cleaned + "\nLIMIT " + limit;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
