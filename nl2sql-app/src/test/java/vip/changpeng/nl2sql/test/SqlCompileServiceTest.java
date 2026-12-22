package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;
import vip.changpeng.nl2sql.types.common.SqlgenConstants;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQL 编译器测试。 */
@SpringBootTest
class SqlCompileServiceTest {

    @Resource
    private ISqlCompileService sqlCompileService;

    // 模型

    private MetaColumnEntity column(String table, String name, String bizName,
                                    ColumnRoleEnumVO role, String dataType) {
        return MetaColumnEntity.builder()
                .tableName(table)
                .name(name)
                .bizName(bizName)
                .dataType(dataType)
                .role(role)
                .queryable(true)
                .sensitive(false)
                .build();
    }

    private MetaTableEntity orderTable() {
        return MetaTableEntity.builder()
                .name("t_order")
                .bizName("订单")
                .queryable(true)
                .sensitive(false)
                .columns(List.of(
                        column("t_order", "id", "订单号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_order", "customer_id", "客户", ColumnRoleEnumVO.FK, "bigint"),
                        column("t_order", "amount", "金额", ColumnRoleEnumVO.MEASURE, "numeric"),
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM, "varchar"),
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME, "timestamp")))
                .build();
    }

    private MetaTableEntity customerTable() {
        return MetaTableEntity.builder()
                .name("t_customer")
                .bizName("客户")
                .queryable(true)
                .sensitive(false)
                .columns(List.of(
                        column("t_customer", "id", "客户号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_customer", "name", "客户名称", ColumnRoleEnumVO.DIM, "varchar")))
                .build();
    }

    private MetaTableEntity orderItemTable() {
        return MetaTableEntity.builder()
                .name("t_order_item")
                .bizName("订单明细")
                .queryable(true)
                .sensitive(false)
                .columns(List.of(
                        column("t_order_item", "sku", "商品", ColumnRoleEnumVO.DIM, "varchar")))
                .build();
    }

    private MetaRelationEntity customerRelation() {
        return MetaRelationEntity.builder()
                .leftTable("t_order")
                .leftColumn("customer_id")
                .rightTable("t_customer")
                .rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE)
                .build();
    }

    /** 一对多：从订单走向明细会复制事实行 */
    private MetaRelationEntity itemRelation() {
        return MetaRelationEntity.builder()
                .leftTable("t_order")
                .leftColumn("id")
                .rightTable("t_order_item")
                .rightColumn("order_id")
                .relType(RelationTypeEnumVO.ONE_TO_MANY)
                .build();
    }

    private MetaMetricEntity metric(String code, String expr, String baseFilter, List<String> requires) {
        return MetaMetricEntity.builder()
                .code(code)
                .bizName(code + "业务名")
                .expr(expr)
                .requires(requires)
                .caliber(MetricCaliberVO.of("口径说明", baseFilter))
                .defaultTimeCol("t_order.created_at")
                .build();
    }

    private SemanticModelAggregate simpleModel() {
        return new SemanticModelAggregate("erp",
                List.of(orderTable(), customerTable(), orderItemTable()),
                List.of(customerRelation(), itemRelation()),
                List.of(
                        metric("order_amount", "SUM(t_order.amount)", null, List.of("t_order")),
                        metric("refund_amount", "SUM(t_order.amount)", null, List.of("t_order")),
                        metric("order_count", "COUNT(*)", null, List.of("t_order")),
                        metric("paid_amount", "SUM(t_order.amount)", "t_order.status = 'PAID'",
                                List.of("t_order")),
                        metric("refunded_amount", "COUNT(*)", "t_order.status = 'REFUND'",
                                List.of("t_order"))));
    }

    private CompiledSqlVO compile(QueryIRVO ir, SqlDialectEnumVO dialect) {
        return sqlCompileService.compile(ir, simpleModel(), dialect);
    }

    // 基本形态

    @Test
    @DisplayName("单指标按月分组：SELECT/GROUP BY 用同一份维度表达式，别名 dt_month")
    void singleMetricWithMonthGrain() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));
        ir.setOrderBy("DESC");

        CompiledSqlVO sql = compile(ir, SqlDialectEnumVO.PG);

        assertTrue(sql.getSql().contains("to_char(t_order.created_at, 'YYYY-MM') AS dt_month"));
        assertTrue(sql.getSql().contains("GROUP BY to_char(t_order.created_at, 'YYYY-MM')"));
        assertTrue(sql.getSql().contains("ORDER BY order_amount DESC"));
        assertTrue(sql.getSql().startsWith("SELECT "));
        assertEquals(List.of("dt_month", "order_amount"), sql.getSelectColumns());
        assertTrue(sql.getParams().isEmpty());
    }

    @Test
    @DisplayName("排序方向按 orderBy 生效：ASC 不能被打成 DESC")
    void orderDirectionIsRespected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));

        ir.setOrderBy("ASC");
        ir.setSortByTime(true);
        assertTrue(compile(ir, SqlDialectEnumVO.PG).getSql().contains("ORDER BY dt_month ASC"),
                compile(ir, SqlDialectEnumVO.PG).getSql());

        ir.setOrderBy("DESC");
        assertTrue(compile(ir, SqlDialectEnumVO.PG).getSql().contains("ORDER BY dt_month DESC"));
    }

    @Test
    @DisplayName("换方言只换时间表达式，输出文本格式必须一致")
    void dialectChangesTimeExpressionOnly() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));

        String pg = compile(ir, SqlDialectEnumVO.PG).getSql();
        String mysql = compile(ir, SqlDialectEnumVO.MYSQL).getSql();

        assertTrue(pg.contains("to_char("));
        assertTrue(mysql.contains("DATE_FORMAT(t_order.created_at, '%Y-%m')"));
        assertFalse(mysql.contains("to_char"));
    }

    @Test
    @DisplayName("周粒度用 ISO 年周组合，不能只取周号")
    void weekGrainUsesIsoYear() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "WEEK")));

        assertTrue(compile(ir, SqlDialectEnumVO.PG).getSql().contains("IYYY-\"W\"IW"));
        assertTrue(compile(ir, SqlDialectEnumVO.MYSQL).getSql().contains("%x-W%v"));
    }

    @Test
    @DisplayName("列表模式：DISTINCT + 按第一个维度升序，不聚合也不套口径")
    void listingModeHasNoAggregate() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of());
        ir.setDimensions(List.of(new DimensionVO("t_order.status", null)));

        CompiledSqlVO sql = compile(ir, SqlDialectEnumVO.PG);

        assertTrue(sql.getSql().startsWith("SELECT DISTINCT t_order.status AS status"), sql.getSql());
        assertTrue(sql.getSql().contains("ORDER BY status"), sql.getSql());
        assertFalse(sql.getSql().contains("GROUP BY"), sql.getSql());
    }

    // 参数化

    @Test
    @DisplayName("过滤条件全部走命名占位符，值进参数表")
    void filtersAreParameterized() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setFilters(List.of(
                new FilterVO("t_order.status", "IN", List.of("PAID", "SHIPPED")),
                new FilterVO("t_order.amount", "GTE", List.of("1000")),
                new FilterVO("t_customer.name", "LIKE", List.of("北京"))));

        CompiledSqlVO sql = compile(ir, SqlDialectEnumVO.PG);

        assertEquals(4, sql.getParams().size());
        assertEquals("PAID", sql.getParams().get("p0"));
        assertEquals("SHIPPED", sql.getParams().get("p1"));
        assertEquals("1000", sql.getParams().get("p2"));
        assertEquals("%北京%", sql.getParams().get("p3"));
        assertTrue(sql.getSql().contains("t_order.status IN (:p0,:p1)"));
        assertTrue(sql.getSql().contains("t_customer.name LIKE :p3"));
        assertFalse(sql.getSql().contains("北京"));
    }

    @Test
    @DisplayName("时间区间右端点是开区间：< 次日，否则当天数据全部漏掉")
    void timeRangeRightBoundIsExclusive() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setTimeRange(new TimeRangeVO("t_order.created_at", "2026-01-01", "2026-03-31"));

        CompiledSqlVO sql = compile(ir, SqlDialectEnumVO.PG);

        assertTrue(sql.getSql().contains("t_order.created_at >= :p0"));
        assertTrue(sql.getSql().contains("t_order.created_at < :p1"));
        assertEquals(LocalDate.of(2026, 1, 1), sql.getParams().get("p0"));
        assertEquals(LocalDate.of(2026, 4, 1), sql.getParams().get("p1"));
    }

    @Test
    @DisplayName("占位符与参数不一致时编译期就失败，不留到执行期")
    void placeholderMismatchFailsFast() {
        CompiledSqlVO broken = new CompiledSqlVO("SELECT 1 WHERE a = :p0", Map.of("p1", "x"), List.of());

        AppException e = assertThrows(AppException.class, broken::verify);
        assertTrue(e.getInfo().contains("不一致"));
    }

    // 分组与筛选

    @Test
    @DisplayName("HAVING 没有分组维度时直接拒绝：恒真或恒假都不是用户要的")
    void havingWithoutGroupByIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setHaving(List.of(new FilterVO("order_amount", "GT", List.of("1000"))));

        AppException e = assertThrows(AppException.class, () -> compile(ir, SqlDialectEnumVO.PG));
        assertTrue(e.getInfo().contains("分组维度"));
    }

    @Test
    @DisplayName("HAVING 比较聚合表达式本身，不能用输出别名")
    void havingUsesAggregateExpression() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_customer.name", null)));
        ir.setHaving(List.of(new FilterVO("order_amount", "GT", List.of("1000000"))));

        CompiledSqlVO sql = compile(ir, SqlDialectEnumVO.PG);

        assertTrue(sql.getSql().contains("HAVING SUM(t_order.amount) > :p0"));
        assertEquals(new BigDecimal("1000000"), sql.getParams().get("p0"));
    }

    @Test
    @DisplayName("分档：NULL 单独一档，否则空值会被算成'大额'")
    void bucketKeepsNullSeparate() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.amount", null,
                List.of(new BigDecimal("50000"), new BigDecimal("100000")))));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("CASE WHEN t_order.amount IS NULL THEN NULL"));
        assertTrue(sql.contains("t_order.amount < 50000 THEN '<50000'"));
        assertTrue(sql.contains("ELSE '>=100000' END"));
        assertTrue(sql.contains("AS bk_amount"));
    }

    // JOIN

    @Test
    @DisplayName("跨表维度自动推导 JOIN 路径，ON 条件由关系图给出")
    void joinPathIsDerived() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_customer.name", null)));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("FROM t_order"));
        assertTrue(sql.contains("JOIN t_customer ON t_order.customer_id = t_customer.id"));
    }

    @Test
    @DisplayName("JOIN 走向'多'端且指标可加时拒绝执行：结果会被静默放大")
    void fanOutWithSumIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order_item.sku", null)));

        AppException e = assertThrows(AppException.class, () -> compile(ir, SqlDialectEnumVO.PG));
        assertTrue(e.getInfo().contains("重复累加"), e.getInfo());
        assertTrue(e.getHint().contains("同粒度"), e.getHint());
    }

    @Test
    @DisplayName("同样的行膨胀，COUNT(*) 指标同样被拒（COUNT 也会被复制放大）")
    void fanOutWithCountIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_count", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order_item.sku", null)));

        assertThrows(AppException.class, () -> compile(ir, SqlDialectEnumVO.PG));
    }

    // 派生列

    @Test
    @DisplayName("比例列：NULLIF 防除零 + CAST 统一精度 + 分子分母各自加括号")
    void ratioUsesNullifAndCast() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("refund_amount", null),
                new MetricRefVO("order_amount", null),
                new MetricRefVO("refund_rate", null, List.of("refund_amount", "order_amount"))));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("CAST((SUM(t_order.amount)) / NULLIF((SUM(t_order.amount)), 0) "
                + "AS DECIMAL(18,6)) AS refund_rate"));
    }

    @Test
    @DisplayName("环比：窗口外再套一层聚合，ORDER BY 用维度表达式而不是别名")
    void momUsesNestedAggregateAndExpressionOrder() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("order_amount_mom", null, null, new PostRefVO("MOM", "order_amount"))));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("LAG((SUM(t_order.amount))) OVER (ORDER BY to_char(t_order.created_at, 'YYYY-MM'))"),
                sql);
        assertTrue(sql.contains("NULLIF(LAG((SUM(t_order.amount))) OVER"), sql);
    }

    @Test
    @DisplayName("同比按粒度回退：按月退 12 期，不能写死")
    void yoyOffsetFollowsGrain() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("order_amount_yoy", null, null, new PostRefVO("YOY", "order_amount"))));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "QUARTER")));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("LAG((SUM(t_order.amount)), 4)"));
    }

    @Test
    @DisplayName("占比：分母是全部行合计，窗口不带 ORDER BY")
    void shareWindowHasNoOrdering() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("amount_share", null, null, new PostRefVO("RATIO_TO_TOTAL", "order_amount"))));
        ir.setDimensions(List.of(new DimensionVO("t_customer.name", null)));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("NULLIF(SUM((SUM(t_order.amount))) OVER (), 0)"));
    }

    @Test
    @DisplayName("派生列名与语义层指标重名时拒绝：表头会出现两个同名不同义的列")
    void derivedNameClashIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("refund_amount", null, null, new PostRefVO("MOM", "order_amount"))));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));

        AppException e = assertThrows(AppException.class, () -> compile(ir, SqlDialectEnumVO.PG));
        assertTrue(e.getInfo().contains("重名"));
    }

    // 口径

    @Test
    @DisplayName("多指标口径不同：逐指标内联 CASE WHEN，不能只取其中一个口径")
    void conflictingCalibersAreInlined() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("paid_amount", null),
                new MetricRefVO("refunded_amount", null)));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("SUM(CASE WHEN t_order.status = 'PAID' THEN t_order.amount END) AS paid_amount"));
        assertTrue(sql.contains("COUNT(CASE WHEN t_order.status = 'REFUND' THEN 1 END) AS refunded_amount"));
    }

    @Test
    @DisplayName("单指标口径放 WHERE，SQL 与无口径时同形")
    void singleCaliberGoesToWhere() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("paid_amount", null)));

        String sql = compile(ir, SqlDialectEnumVO.PG).getSql();

        assertTrue(sql.contains("WHERE (t_order.status = 'PAID')"));
        assertTrue(sql.contains("SELECT SUM(t_order.amount) AS paid_amount"));
    }

    // 行数

    @Test
    @DisplayName("limit 缺省用默认值，超上限按上限裁剪")
    void limitDefaultsAndClamps() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        assertTrue(compile(ir, SqlDialectEnumVO.PG).getSql()
                .endsWith("LIMIT " + SqlgenConstants.DEFAULT_LIMIT));

        ir.setLimit(SqlgenConstants.MAX_LIMIT + 1000);
        assertTrue(compile(ir, SqlDialectEnumVO.PG).getSql()
                .endsWith("LIMIT " + SqlgenConstants.MAX_LIMIT));
    }
}
