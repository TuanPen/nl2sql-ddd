package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlGuardPolicyVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlGuardService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQL 安全网关测试（真实 Calcite 解析，不连数据库）。 */
@SpringBootTest
class SqlGuardServiceTest {

    @Resource
    private ISqlGuardService sqlGuardService;

    // 模型

    private MetaColumnEntity column(String table, String name, ColumnRoleEnumVO role,
                                    Boolean queryable, Boolean sensitive) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(name)
                .dataType("numeric").role(role)
                .queryable(queryable).sensitive(sensitive)
                .build();
    }

    private MetaTableEntity orderTable() {
        return MetaTableEntity.builder()
                .name("t_order").bizName("订单")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "id", ColumnRoleEnumVO.ID, true, false),
                        column("t_order", "amount", ColumnRoleEnumVO.MEASURE, true, false),
                        column("t_order", "status", ColumnRoleEnumVO.ENUM, true, false),
                        column("t_order", "created_at", ColumnRoleEnumVO.TIME, true, false),
                        column("t_order", "inner_note", ColumnRoleEnumVO.DIM, false, false)))
                .build();
    }

    /** 敏感表：检索层不召回它，但模型仍可能直接写它的名字 */
    private MetaTableEntity secretTable() {
        return MetaTableEntity.builder()
                .name("t_secret").bizName("内部表")
                .queryable(true).sensitive(true)
                .columns(List.of(column("t_secret", "salary", ColumnRoleEnumVO.MEASURE, true, true)))
                .build();
    }

    private SemanticModelAggregate model() {
        return new SemanticModelAggregate("erp", List.of(orderTable(), secretTable()), List.of(), List.of());
    }

    private String checkChannelA(String sql) {
        return sqlGuardService.check(sql, model(), SqlDialectEnumVO.PG, SqlGuardPolicyVO.defaults());
    }

    private String checkChannelB(String sql) {
        return checkChannelB(sql, SqlGuardPolicyVO.defaults());
    }

    private String checkChannelB(String sql, SqlGuardPolicyVO policy) {
        return sqlGuardService.checkFreeform(sql, model(), SqlDialectEnumVO.PG, policy);
    }

    // 通道 A

    @Test
    @DisplayName("通道 A：合法 SQL 通过，未声明行数上限时追加 LIMIT")
    void channelAAppendsLimit() {
        String out = checkChannelA("SELECT status, SUM(amount) FROM t_order GROUP BY status");

        assertTrue(out.endsWith("LIMIT 200"), out);
        assertTrue(out.contains("FROM t_order"));
    }

    @Test
    @DisplayName("通道 A：已有 LIMIT 时不重复追加")
    void channelAKeepsExistingLimit() {
        String out = checkChannelA("SELECT status FROM t_order LIMIT 5");

        assertTrue(out.endsWith("LIMIT 5"), out);
        assertFalse(out.contains("LIMIT 200"));
    }

    @Test
    @DisplayName("通道 A：命名占位符能解析，且原样返回给执行层")
    void channelANamedParamsSurvive() {
        String sql = "SELECT status FROM t_order WHERE amount >= :p0 AND created_at < :p1";

        String out = checkChannelA(sql);

        assertTrue(out.contains(":p0") && out.contains(":p1"), out);
    }

    @Test
    @DisplayName("只读：写操作与多语句一律拒绝")
    void writeStatementsAreRejected() {
        assertThrows(AppException.class, () -> checkChannelA("DELETE FROM t_order"));
        assertThrows(AppException.class, () -> checkChannelA("UPDATE t_order SET amount = 0"));
        assertThrows(AppException.class, () -> checkChannelA("INSERT INTO t_order VALUES (1)"));
    }

    @Test
    @DisplayName("表白名单：敏感表不在清单里，写它的名字就拒")
    void sensitiveTableIsRejected() {
        AppException e = assertThrows(AppException.class,
                () -> checkChannelA("SELECT SUM(salary) FROM t_secret"));

        assertTrue(e.getInfo().contains("不在授权清单内"), e.getInfo());
    }

    @Test
    @DisplayName("字段名撞表名不会被误判成列（created_at 里含 create 不是问题，表名本身要跳过）")
    void tableNameIsNotTreatedAsColumn() {
        String out = checkChannelB("SELECT t_order.amount FROM t_order");

        assertTrue(out.contains("t_order.amount"), out);
    }

    // 通道 B：函数

    @Test
    @DisplayName("★ 聚合函数必须在白名单里：Calcite 解析期把它们也当成未解析函数")
    void aggregateFunctionsPass() {
        String sql = "SELECT status, SUM(amount), COUNT(*), AVG(amount), MIN(amount), MAX(amount) "
                + "FROM t_order GROUP BY status";

        String out = checkChannelB(sql);

        assertTrue(out.contains("GROUP BY status"), out);
    }

    @Test
    @DisplayName("不在白名单的函数被拒，并说明只允许哪几类")
    void unknownFunctionIsRejected() {
        AppException e = assertThrows(AppException.class,
                () -> checkChannelB("SELECT pg_read_file('/etc/passwd') FROM t_order"));

        assertTrue(e.getInfo().contains("不在白名单"), e.getInfo());
    }

    @Test
    @DisplayName("目标库没有的函数被拒，hint 给出替代写法（模型下一轮才改得动）")
    void dialectUnsupportedFunctionIsRejected() {
        AppException e = assertThrows(AppException.class,
                () -> sqlGuardService.checkFreeform(
                        "SELECT SUM(TO_DATE(created_at)) FROM t_order",
                        model(), SqlDialectEnumVO.MYSQL, SqlGuardPolicyVO.defaults()));

        assertTrue(e.getInfo().contains("不存在"), e.getInfo());
        assertTrue(e.getHint().contains("STR_TO_DATE"), e.getHint());
    }

    // 通道 B：列与结构

    @Test
    @DisplayName("列白名单：元数据里 queryable=false 的列不许查")
    void unqueryableColumnIsRejected() {
        AppException e = assertThrows(AppException.class,
                () -> checkChannelB("SELECT inner_note FROM t_order"));

        assertTrue(e.getInfo().contains("不在授权清单内"), e.getInfo());
    }

    @Test
    @DisplayName("SELECT 别名与 CURRENT_DATE 不算未知列，否则正常 SQL 会被自家网关拒掉")
    void aliasesAndReservedIdentifiersPass() {
        String out = checkChannelB(
                "SELECT SUM(amount) AS total, CURRENT_DATE AS today FROM t_order WHERE created_at <= CURRENT_DATE");

        assertTrue(out.contains("AS total"), out);
    }

    @Test
    @DisplayName("子查询里的表也要过白名单：敏感表藏在 WHERE 子查询里同样拒")
    void tableInsideSubqueryIsChecked() {
        AppException e = assertThrows(AppException.class,
                () -> checkChannelB("SELECT amount FROM t_order "
                        + "WHERE amount > (SELECT MAX(salary) FROM t_secret)"));

        assertTrue(e.getInfo().contains("t_secret"), e.getInfo());
    }

    @Test
    @DisplayName("子查询深度超上限时拒绝")
    void deepSubqueryIsRejected() {
        SqlGuardPolicyVO strict = SqlGuardPolicyVO.builder().maxSubqueryDepth(1).build();

        AppException e = assertThrows(AppException.class,
                () -> checkChannelB("SELECT x.amount FROM (SELECT amount FROM t_order) x", strict));

        assertTrue(e.getInfo().contains("嵌套"), e.getInfo());
    }

    @Test
    @DisplayName("超长 SQL 在解析前就被拒（连 parser 都不该碰）")
    void oversizedSqlIsRejected() {
        SqlGuardPolicyVO tiny = SqlGuardPolicyVO.builder().maxSqlLength(20).build();
        String longSql = "SELECT amount FROM t_order WHERE status IN ('a','b','c','d','e','f')";

        AppException e = assertThrows(AppException.class, () -> checkChannelB(longSql, tiny));

        assertTrue(e.getInfo().contains("过长"), e.getInfo());
    }

    @Test
    @DisplayName("有 OFFSET 没 LIMIT 时拒绝：追加 LIMIT 到末尾会变成非法语法")
    void offsetWithoutLimitIsRejected() {
        AppException e = assertThrows(AppException.class,
                () -> checkChannelB("SELECT amount FROM t_order OFFSET 10 ROWS"));

        assertTrue(e.getInfo().contains("OFFSET"), e.getInfo());
    }

    @Test
    @DisplayName("MySQL 方言能解析反引号标识符，PG 方言下同一句会被拒")
    void mysqlDialectAcceptsBackticks() {
        String sql = "SELECT `amount` FROM `t_order`";

        String out = sqlGuardService.checkFreeform(sql, model(), SqlDialectEnumVO.MYSQL,
                SqlGuardPolicyVO.defaults());
        assertTrue(out.contains("`amount`"), out);

        assertThrows(AppException.class,
                () -> sqlGuardService.checkFreeform(sql, model(), SqlDialectEnumVO.PG,
                        SqlGuardPolicyVO.defaults()));
    }

    @Test
    @DisplayName("策略缺省时用常量兜底，不会因为漏配而查到 0 行")
    void policyFallsBackToConstants() {
        SqlGuardPolicyVO empty = SqlGuardPolicyVO.builder().defaultRowLimit(0).maxSubqueryDepth(0).build();

        assertTrue(empty.effectiveRowLimit() > 0);
        assertTrue(empty.effectiveMaxDepth() > 0);
        assertTrue(empty.functionAllowed("SUM"));
    }
}
