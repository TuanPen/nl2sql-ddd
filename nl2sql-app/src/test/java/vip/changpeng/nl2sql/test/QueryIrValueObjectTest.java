package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CombineVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompositeQueryVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DateExprVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostOpEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeGrainEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** IR 值对象的结构规则测试。 */
class QueryIrValueObjectTest {

    // 指标与兼容字段

    @Test
    @DisplayName("metric 与 metrics 恒等：设单指标补出列表，设列表覆盖单指标")
    void metricAndMetricsStayConsistent() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetric("order_amount");
        assertEquals(1, ir.getMetrics().size());
        assertEquals("order_amount", ir.getMetrics().get(0).getCode());

        ir.setMetrics(List.of(new MetricRefVO("a", null), new MetricRefVO("b", null)));
        assertEquals("a", ir.getMetric());
        assertFalse(ir.listing());
    }

    @Test
    @DisplayName("指标列表为空时按 metric 兜底成单元素，历史格式不丢")
    void emptyMetricsFallsBackToMetric() {
        QueryIRVO ir = new QueryIRVO("order_amount", List.of(), List.of(), null, "DESC", 10);
        assertEquals(1, ir.getMetrics().size());
        assertEquals("order_amount", ir.getMetric());
    }

    @Test
    @DisplayName("归一化 trim 时不得丢掉后置算子")
    void normalizationKeepsPostOperator() {
        MetricRefVO raw = new MetricRefVO(" order_amount ", null,
                null, new PostRefVO("MOM", "order_amount"));
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(raw));

        MetricRefVO kept = ir.getMetrics().get(0);
        assertEquals("order_amount", kept.getCode());
        assertTrue(kept.hasPost());
        assertEquals(PostOpEnumVO.MOM, kept.getPost().opEnum());
    }

    @Test
    @DisplayName("post.op 为空的残片当成没有后置算子")
    void postWithoutOpIsDropped() {
        MetricRefVO ref = new MetricRefVO("cnt", null, null, new PostRefVO(null, "cnt"));
        assertFalse(ref.hasPost());
        assertNull(ref.getPost());
    }

    @Test
    @DisplayName("空 ratioOf 归一成 null，ratio() 只判一次")
    void emptyRatioOfBecomesNull() {
        MetricRefVO ref = new MetricRefVO("refund_rate", null, List.of());
        assertNull(ref.getRatioOf());
        assertFalse(ref.ratio());

        MetricRefVO real = new MetricRefVO("refund_rate", null, List.of("r", "o"));
        assertTrue(real.ratio());
    }

    @Test
    @DisplayName("指标输出名：有别名用别名，否则用 code")
    void outputNamePrefersAlias() {
        assertEquals("订单额", new MetricRefVO("order_amount", "订单额").outputName());
        assertEquals("order_amount", new MetricRefVO("order_amount", "  ").outputName());
    }

    // 维度

    @Test
    @DisplayName("粒度统一大写，别名按 dt_/bk_/原列 三态")
    void dimensionAliasRules() {
        DimensionVO time = new DimensionVO("t_order.created_at", "month");
        assertEquals("MONTH", time.getGrain());
        assertEquals("dt_month", time.alias());
        assertTrue(time.grainValid());

        DimensionVO bucket = new DimensionVO("t_order.amount", null,
                List.of(new BigDecimal("50000"), new BigDecimal("100000")));
        assertTrue(bucket.bucketized());
        assertEquals("bk_amount", bucket.alias());

        DimensionVO plain = new DimensionVO("t_order.channel", null);
        assertEquals("channel", plain.alias());
        assertFalse(plain.bucketized());
    }

    @Test
    @DisplayName("未知粒度可被识别，交给校验层给清单")
    void unknownGrainIsDetectable() {
        DimensionVO dim = new DimensionVO("t_order.created_at", "季度");
        assertFalse(dim.grainValid());
        assertNull(dim.grainEnum());
        assertNotNull(TimeGrainEnumVO.getByCode("MONTH"));
    }

    @Test
    @DisplayName("已是最细粒度的时间列不进 drillable，避免给出点不动的入口")
    void drillableExcludesFinestGrain() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(
                new DimensionVO("t_order.created_at", "MONTH"),
                new DimensionVO("t_order.paid_at", "DAY"),
                new DimensionVO("t_order.week_at", "WEEK"),
                new DimensionVO("t_order.channel", null)));

        List<String> drillable = ir.drillableColumns();
        // 年/季/月还能往下细一层，放行
        assertTrue(drillable.contains("dt_month"), "月还应能下钻到日");
        // 日/周已经到底：列出来用户点了才收到 400，属体验缺陷
        assertFalse(drillable.contains("dt_day"), "日已最细，不该出现在下钻目标里");
        assertFalse(drillable.contains("dt_week"), "周已最细，不该出现在下钻目标里");
        // 普通维度不受影响
        assertTrue(drillable.contains("channel"));
    }

    @Test
    @DisplayName("时间粒度维度可下钻（粒度细化）；分档维度不可下钻")
    void drillableColumnsExcludeBucketOnly() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(
                new DimensionVO("t_order.created_at", "MONTH"),
                new DimensionVO("t_order.amount", null, List.of(new BigDecimal("100"))),
                new DimensionVO("t_order.channel", null)));

        // 时间维度（dt_month）现在可以下钻：语义是"粒度细化"（月→日）， 走的是「按时间区间过滤 + 换细 grain」那条路径，不是加等值过滤。
        assertEquals(List.of("dt_month", "channel"), ir.drillableColumns());
        assertFalse(ir.drillableColumns().contains("bk_amount"),
                "分档维度不该出现在下钻目标里");
        ir.setSortByTime(true);
        assertTrue(ir.sortsByTimeDimension());
    }

    // 过滤

    @Test
    @DisplayName("运算符缺省 EQ、统一大写，非法值可被识别")
    void filterOpNormalization() {
        assertEquals("EQ", new FilterVO().getOp());
        assertEquals("NOT_IN", new FilterVO("t.c", " not_in ", List.of("a")).getOp());
        assertNull(new FilterVO("t.c", "GOWTH", List.of("a")).opEnum());
        assertEquals(FilterOpEnumVO.IN, new FilterVO("t.c", "in", List.of("a")).opEnum());
    }

    @Test
    @DisplayName("运算符的操作数个数：IS NULL 为 0，BETWEEN 为 2")
    void filterOpArity() {
        assertEquals(0, FilterOpEnumVO.IS_NULL.requiredValueCount());
        assertEquals(2, FilterOpEnumVO.BETWEEN.requiredValueCount());
        assertEquals(1, FilterOpEnumVO.IN.requiredValueCount());
        assertFalse(FilterOpEnumVO.IS_NOT_NULL.needsValues());
    }

    // 拷贝方法

    @Test
    @DisplayName("换单指标时裁掉引用旧指标的 HAVING")
    void withSingleMetricDropsStaleHaving() {
        QueryIRVO ir = new QueryIRVO("order_amount",
                List.of(new MetricRefVO("order_amount", null), new MetricRefVO("order_count", null)),
                List.of(), List.of(new FilterVO("order_count", "GT", List.of("10"))),
                null, null, "DESC", null, 10);

        QueryIRVO replaced = ir.withSingleMetric("refund_amount");
        assertEquals("refund_amount", replaced.getMetric());
        assertTrue(replaced.getHaving().isEmpty());
        assertEquals(10, replaced.getLimit());
    }

    @Test
    @DisplayName("拷贝保留 sortByTime，下钻之后排序键不退化")
    void copyKeepsSortFlag() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));
        ir.setSortByTime(true);

        QueryIRVO drilled = ir.withFiltersAndDimensions(
                List.of(new FilterVO("t_order.channel", "EQ", List.of("线上"))),
                List.of(new DimensionVO("t_order.created_at", "MONTH")),
                "DESC");
        assertTrue(drilled.timeSorted());
        assertEquals(1, drilled.getFilters().size());
    }

    @Test
    @DisplayName("sortByTime 为 false 等价于没给，不写进序列化")
    void sortByTimeFalseBecomesNull() {
        QueryIRVO ir = new QueryIRVO();
        ir.setSortByTime(false);
        assertNull(ir.getSortByTime());
        assertFalse(ir.timeSorted());
    }

    // 时间

    @Test
    @DisplayName("相对时间归一：今年取首尾、上月取首尾、近N天取区间")
    void dateExprNormalizesRelativeTerms() {
        LocalDate today = LocalDate.now();

        assertEquals(today.withDayOfYear(1).toString(), DateExprVO.parse("今年", false).getIsoDate());
        assertEquals(today.with(java.time.temporal.TemporalAdjusters.lastDayOfYear()).toString(),
                DateExprVO.parse("今年", true).getIsoDate());

        LocalDate lastMonth = today.minusMonths(1);
        assertEquals(lastMonth.withDayOfMonth(1).toString(), DateExprVO.parse("上个月", false).getIsoDate());
        assertEquals(lastMonth.with(java.time.temporal.TemporalAdjusters.lastDayOfMonth()).toString(),
                DateExprVO.parse("上个月", true).getIsoDate());

        assertEquals(today.minusDays(30).toString(), DateExprVO.parse("近30天", false).getIsoDate());
        assertEquals(today.toString(), DateExprVO.parse("近30天", true).getIsoDate());
    }

    @Test
    @DisplayName("年月与带时间的 ISO 都能归一；无法解析返回 null 而不是抛异常")
    void dateExprParsesPartialAndIso() {
        assertEquals("2026-03-31", DateExprVO.parse("2026-03", true).getIsoDate());
        assertEquals("2026-03-01", DateExprVO.parse("2026-03", false).getIsoDate());
        assertEquals("2026-12-31", DateExprVO.parse("2026", true).getIsoDate());
        assertEquals("2026-03-15", DateExprVO.parse("2026-03-15 08:00:00", false).getIsoDate());
        assertNull(DateExprVO.parse("不知道什么时候", false));
        assertNull(DateExprVO.parse("  ", false));
    }

    @Test
    @DisplayName("时间范围两端都没给时视为无约束")
    void timeRangeUnbounded() {
        assertTrue(new TimeRangeVO("t_order.created_at", null, null).unbounded());
        assertFalse(new TimeRangeVO("t_order.created_at", "2026-01-01", null).unbounded());
    }

    // 后置算子

    @Test
    @DisplayName("同比回退期数按粒度算，不能一律 12")
    void yoyOffsetDependsOnGrain() {
        assertEquals(12, PostOpEnumVO.YOY.lagOffset(TimeGrainEnumVO.MONTH));
        assertEquals(4, PostOpEnumVO.YOY.lagOffset(TimeGrainEnumVO.QUARTER));
        assertEquals(52, PostOpEnumVO.YOY.lagOffset(TimeGrainEnumVO.WEEK));
        assertEquals(1, PostOpEnumVO.YOY.lagOffset(TimeGrainEnumVO.YEAR));
        assertEquals(1, PostOpEnumVO.MOM.lagOffset(TimeGrainEnumVO.MONTH));
        assertFalse(PostOpEnumVO.RATIO_TO_TOTAL.needsOrdering());
        assertTrue(PostOpEnumVO.CUMULATIVE.needsOrdering());
    }

    @Test
    @DisplayName("占比后缀用 _share，避免 0.0987 被误读成 9.87%")
    void ratioSuffixIsShare() {
        assertEquals("_share", PostOpEnumVO.RATIO_TO_TOTAL.getSuffix());
        assertEquals("_mom", PostOpEnumVO.MOM.getSuffix());
    }

    // 复合查询

    @Test
    @DisplayName("复合计划下标越界可被识别")
    void compositeIndexBound() {
        CompositeQueryVO composite = new CompositeQueryVO(
                List.of(new QueryIRVO("refund_cnt", List.of(), List.of(), null, null, null),
                        new QueryIRVO("order_cnt", List.of(), List.of(), null, null, null)),
                new CombineVO("DIV", 0, 1, "refund_rate"));

        assertTrue(composite.indexValid(1));
        assertFalse(composite.indexValid(2));
        assertEquals("DIV", composite.getCombine().getOp());
        assertNotNull(composite.getCombine().opEnum());
    }

    @Test
    @DisplayName("模型把月末写成 2-29 时夹到当月最后一天，而不是抛异常")
    void impossibleMonthEndIsClamped() {
        // 真实模型对「上个月」的右端点会写 2026-02-29（按月末推，没算平年）。
        assertEquals("2026-02-28", DateExprVO.parse("2026-02-29", true).getIsoDate());
        assertEquals("2026-02-28", DateExprVO.parse("2026-02-29", false).getIsoDate());
        assertEquals("2026-04-30", DateExprVO.parse("2026-04-31", true).getIsoDate());
        // 闰年要保留 2-29 本身，不能一律夹成 28
        assertEquals("2024-02-29", DateExprVO.parse("2024-02-29", true).getIsoDate());
    }

    @Test
    @DisplayName("整月写法由系统取月末，模型不必自己算天数")
    void monthOnlyTakesPeriodEnd() {
        assertEquals("2026-02-01", DateExprVO.parse("2026-02", false).getIsoDate());
        assertEquals("2026-02-28", DateExprVO.parse("2026-02", true).getIsoDate());
        assertEquals("2026-01-01", DateExprVO.parse("2026", false).getIsoDate());
        assertEquals("2026-12-31", DateExprVO.parse("2026", true).getIsoDate());
    }

    @Test
    @DisplayName("非法月份返回 null 交给上层报错，不抛异常打断整条链路")
    void invalidMonthReturnsNull() {
        assertNull(DateExprVO.parse("2026-13-01", true));
        assertNull(DateExprVO.parse("2026-00", true));
        assertNull(DateExprVO.parse("不知道", true));
    }
}
