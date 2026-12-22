package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;
import vip.changpeng.nl2sql.infrastructure.adapter.port.CalciteAggExtractAdapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQL → 聚合结构（只解析，不连库）。 */
class AggExtractTest {

    private final CalciteAggExtractAdapter adapter = new CalciteAggExtractAdapter();

    @Test
    @DisplayName("表别名还原成真实表名，否则采纳后编译报「表不存在」")
    void tableAliasIsResolved() {
        AggSampleVO out = adapter.extract("SELECT SUM(o.qty) FROM orders o");

        assertNotNull(out);
        assertEquals(1, out.getAggregations().size());
        assertEquals("SUM(orders.qty)", out.getAggregations().get(0));
        assertTrue(out.getTables().contains("orders"));
    }

    @Test
    @DisplayName("显式 AS 别名同样还原")
    void explicitAliasIsResolved() {
        AggSampleVO out = adapter.extract("SELECT SUM(o.amount) FROM orders AS o");

        assertNotNull(out);
        assertEquals("SUM(orders.amount)", out.getAggregations().get(0));
        // 别名本身不该被当成表
        assertFalse(out.getTables().contains("o"));
    }

    @Test
    @DisplayName("schema 前缀必须保留：内省把非默认 schema 并进了表名")
    void schemaPrefixIsKept() {
        AggSampleVO out = adapter.extract(
                "SELECT SUM(biz_demo.sales_order.qty) FROM biz_demo.sales_order");

        assertNotNull(out);
        assertEquals("SUM(biz_demo.sales_order.qty)", out.getAggregations().get(0));
        assertTrue(out.getTables().contains("biz_demo.sales_order"));
    }

    @Test
    @DisplayName("COUNT(*) 保持星号，不被当列名")
    void countStar() {
        AggSampleVO out = adapter.extract("SELECT COUNT(*) FROM orders");

        assertNotNull(out);
        assertEquals("COUNT(*)", out.getAggregations().get(0));
    }

    @Test
    @DisplayName("列别名被剥掉：AS total 不属于表达式")
    void selectAliasIsStripped() {
        AggSampleVO out = adapter.extract("SELECT SUM(o.amount) AS total_amount FROM orders o");

        assertNotNull(out);
        assertEquals("SUM(orders.amount)", out.getAggregations().get(0));
    }

    @Test
    @DisplayName("一条 SQL 里的多个聚合是两个独立候选")
    void multipleAggregations() {
        AggSampleVO out = adapter.extract("SELECT SUM(o.qty), COUNT(*) FROM orders o");

        assertNotNull(out);
        assertEquals(2, out.getAggregations().size());
        assertTrue(out.getAggregations().contains("SUM(orders.qty)"));
        assertTrue(out.getAggregations().contains("COUNT(*)"));
    }

    @Test
    @DisplayName("GROUP BY 与 WHERE 列被记下来，用于给人的提示")
    void groupByAndFilterColumns() {
        AggSampleVO out = adapter.extract(
                "SELECT o.customer, SUM(o.amount) FROM orders o "
                        + "WHERE o.status = 'PAID' GROUP BY o.customer");

        assertNotNull(out);
        assertTrue(out.getGroupByColumns().contains("customer"));
        assertTrue(out.getFilterColumns().contains("status"));
        // 过滤值不进表达式：口径不能由机器代劳
        assertFalse(out.getAggregations().get(0).toLowerCase().contains("paid"));
    }

    @Test
    @DisplayName("没有聚合的 SQL 返回 null，让统计能区分「解析不了」与「没有聚合」")
    void noAggregationReturnsNull() {
        assertNull(adapter.extract("SELECT customer, amount FROM orders"));
    }

    @Test
    @DisplayName("空 SQL 与不可解析 SQL 都返回 null 而不是抛异常")
    void unparseableReturnsNull() {
        assertNull(adapter.extract(null));
        assertNull(adapter.extract("  "));
        assertNull(adapter.extract("SELECT ((( FROM"));
    }

    @Test
    @DisplayName("非聚合函数不算指标（ROUND 是表达式的一部分）")
    void scalarFunctionIsNotAnAggregation() {
        assertNull(adapter.extract("SELECT ROUND(o.amount, 2) FROM orders o"));
    }

    @Test
    @DisplayName("被 ROUND 包裹的聚合要抽出来——真实日志里这种写法比裸 SUM 更常见")
    void aggregateWrappedByScalarFunctionIsPicked() {
        AggSampleVO out = adapter.extract(
                "SELECT ROUND(SUM(o.total_amount), 2) AS total FROM orders o");

        assertNotNull(out);
        assertEquals("SUM(orders.total_amount)", out.getAggregations().get(0));
    }

    @Test
    @DisplayName("嵌套的 ROUND(AVG(DATEDIFF(..))) 也能抽到 AVG 那一层")
    void nestedScalarWrapping() {
        AggSampleVO out = adapter.extract(
                "SELECT ROUND(AVG(DATEDIFF(o.end_time, o.start_time)), 2) AS avg_days FROM orders o");

        assertNotNull(out);
        assertTrue(out.getAggregations().get(0).startsWith("AVG("));
        assertTrue(out.getAggregations().get(0).contains("orders.end_time"));
    }

    @Test
    @DisplayName("一项里有两个聚合时整项放弃：SUM(a) - SUM(b) 抽哪个都是错的")
    void twoAggregatesInOneItemIsRejected() {
        assertNull(adapter.extract("SELECT SUM(o.a) - SUM(o.b) FROM orders o"));
    }

    @Test
    @DisplayName("COUNT(DISTINCT x) 的 DISTINCT 不能被丢掉，否则语义变成 COUNT(x)")
    void countDistinctKeepsTheKeyword() {
        AggSampleVO out = adapter.extract("SELECT COUNT(DISTINCT o.customer_id) FROM orders o");

        assertNotNull(out);
        assertEquals("COUNT(DISTINCT orders.customer_id)", out.getAggregations().get(0));
    }

    @Test
    @DisplayName("子查询别名不当表名：t.amount 里的 t 不是表，整条放弃")
    void subqueryAliasIsRejected() {
        assertNull(adapter.extract(
                "SELECT ROUND(AVG(t.amount), 2) FROM (SELECT amount FROM orders) t"));
    }

    @Test
    @DisplayName("子查询外层仍按真实表解析：ROUND(AVG(o.x)) 里的 o 还原成 orders")
    void outerAggregateOverAliasedTableStillWorks() {
        AggSampleVO out = adapter.extract(
                "SELECT ROUND(AVG(o.amount), 2) FROM orders o");

        assertNotNull(out);
        assertEquals("AVG(orders.amount)", out.getAggregations().get(0));
    }
}
