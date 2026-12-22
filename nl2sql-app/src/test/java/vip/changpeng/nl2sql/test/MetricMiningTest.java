package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.AggSampleVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftConfidenceEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricDraftVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMiningResultVO;
import vip.changpeng.nl2sql.domain.meta.service.impl.MetricMiningServiceImpl;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 指标挖掘的聚类规则（纯计算，不连库）。 */
class MetricMiningTest {

    /** cluster 不走解析端口，传 null 即可 */
    private final MetricMiningServiceImpl service = new MetricMiningServiceImpl(null);

    private static AggSampleVO sample(String channel, String question, String aggregation) {
        return AggSampleVO.builder()
                .channel(channel)
                .question(question)
                .aggregation(aggregation)
                .table("orders")
                .build();
    }

    private static SemanticModelAggregate emptyModel(MetaMetricEntity... metrics) {
        return new SemanticModelAggregate("erp", List.of(), List.of(), List.of(metrics));
    }

    private MetricMiningResultVO mine(List<AggSampleVO> samples, SemanticModelAggregate model) {
        return service.cluster(samples, model, 30);
    }

    @Test
    @DisplayName("通道B两次独立重写即通过，且是 HIGH")
    void freeformTwiceIsEnough() {
        MetricMiningResultVO result = mine(List.of(
                sample("freeform", "上月销售额", "SUM(orders.amount)"),
                sample("freeform", "上个月卖了多少钱", "SUM(orders.amount)")
        ), emptyModel());

        assertEquals(1, result.getDrafts().size());
        MetricDraftVO draft = result.getDrafts().get(0);
        assertEquals(2, draft.getFreeformHits());
        assertEquals(0, draft.getIrDistinctQuestions());
        assertEquals(2, draft.getScore());
        assertEquals(MetricDraftConfidenceEnumVO.HIGH, draft.getConfidence());
    }

    @Test
    @DisplayName("通道A同一问句重放五次仍不通过——那不是五次需求")
    void irRepeatedQuestionDoesNotCount() {
        List<AggSampleVO> samples = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            samples.add(sample("ir", "上月销售额", "SUM(orders.amount)"));
        }
        MetricMiningResultVO result = mine(samples, emptyModel());

        assertTrue(result.getDrafts().isEmpty());
        assertEquals(0, result.getDiagnosis().getKept());
        // 五次执行去重后只有一个问句，门槛是 3
        assertEquals(1, result.getDiagnosis().getBelowThreshold());
    }

    @Test
    @DisplayName("通道A三个不同问句通过，置信度是 MEDIUM 而不是 HIGH")
    void irThreeDistinctQuestionsPass() {
        MetricMiningResultVO result = mine(List.of(
                sample("ir", "上月销售额", "SUM(orders.amount)"),
                sample("ir", "上个月卖了多少钱", "SUM(orders.amount)"),
                sample("ir", "销售额是多少", "SUM(orders.amount)")
        ), emptyModel());

        assertEquals(1, result.getDrafts().size());
        MetricDraftVO draft = result.getDrafts().get(0);
        assertEquals(3, draft.getIrDistinctQuestions());
        assertEquals(0, draft.getFreeformHits());
        assertEquals(MetricDraftConfidenceEnumVO.MEDIUM, draft.getConfidence());
    }

    @Test
    @DisplayName("通道B一次 + 通道A两个问句不通过：弱信号相加不能凑成强信号")
    void mixedWeakSignalsDoNotPass() {
        MetricMiningResultVO result = mine(List.of(
                sample("freeform", "上月销售额", "SUM(orders.amount)"),
                sample("ir", "上个月卖了多少钱", "SUM(orders.amount)"),
                sample("ir", "销售额是多少", "SUM(orders.amount)")
        ), emptyModel());

        assertTrue(result.getDrafts().isEmpty());
        assertEquals(1, result.getDiagnosis().getBelowThreshold());
    }

    @Test
    @DisplayName("已有同表达式的指标不再建议，计入 alreadyExists")
    void existingMetricIsSkipped() {
        SemanticModelAggregate model = emptyModel(MetaMetricEntity.builder()
                .code("sales_amount")
                .expr("SUM(orders.amount)")
                .build());

        MetricMiningResultVO result = mine(List.of(
                sample("freeform", "上月销售额", "sum( orders.amount )"),
                sample("freeform", "上个月卖了多少钱", "SUM(orders.amount)")
        ), model);

        assertTrue(result.getDrafts().isEmpty());
        assertEquals(1, result.getDiagnosis().getAlreadyExists());
        assertEquals(0, result.getDiagnosis().getBelowThreshold());
    }

    @Test
    @DisplayName("按综合分数降序：A 通道四个问句排在 B 通道两次重写之前")
    void orderingByScore() {
        MetricMiningResultVO result = mine(List.of(
                sample("freeform", "q1", "SUM(orders.qty)"),
                sample("freeform", "q2", "SUM(orders.qty)"),
                sample("ir", "a", "COUNT(*)"),
                sample("ir", "b", "COUNT(*)"),
                sample("ir", "c", "COUNT(*)"),
                sample("ir", "d", "COUNT(*)")
        ), emptyModel());

        assertEquals(2, result.getDrafts().size());
        assertEquals(4, result.getDrafts().get(0).getScore());
        assertEquals("count(*)", result.getDrafts().get(0).getExpr().toLowerCase());
        assertEquals(2, result.getDrafts().get(1).getScore());
    }

    @Test
    @DisplayName("没有样本时诊断说「没有可挖掘的日志」，而不是让人以为功能坏了")
    void emptySamplesExplainWhy() {
        MetricMiningResultVO result = mine(List.of(), emptyModel());

        assertTrue(result.getDrafts().isEmpty());
        assertEquals(0, result.getDiagnosis().getScannedLogs());
        assertTrue(result.getDiagnosis().getConclusion().contains("没有可挖掘"));
        assertFalse(result.getDiagnosis().getNextAction().isBlank());
    }

    @Test
    @DisplayName("有样本但没有聚合时，结论指向「只认聚合函数」而不是「继续积累」")
    void noAggregatesPointsAtFunctionWhitelist() {
        AggSampleVO noAgg = AggSampleVO.builder()
                .channel("ir")
                .question("订单明细")
                .table("orders")
                .build();

        MetricMiningResultVO result = mine(List.of(noAgg), emptyModel());

        assertEquals(0, result.getDiagnosis().getCandidateGroups());
        assertTrue(result.getDiagnosis().getConclusion().contains("聚合表达式"));
    }

    @Test
    @DisplayName("WHERE 里过滤过的列会写进 note，但不被当作口径")
    void filterColumnsAreWarnedNotAdopted() {        AggSampleVO withFilter = AggSampleVO.builder()
                .channel("freeform")
                .question("上月销售额")
                .aggregation("SUM(orders.amount)")
                .table("orders")
                .filterColumn("status")
                .build();
        AggSampleVO second = AggSampleVO.builder()
                .channel("freeform")
                .question("上个月卖了多少钱")
                .aggregation("SUM(orders.amount)")
                .table("orders")
                .filterColumn("status")
                .build();

        MetricMiningResultVO result = mine(List.of(withFilter, second), emptyModel());

        MetricDraftVO draft = result.getDrafts().get(0);
        assertTrue(draft.getFilterColumns().contains("status"));
        assertTrue(draft.getNote().contains("status"));
        // 表达式里不能出现原 SQL 的过滤值——那是猜出来的口径
        assertFalse(draft.getExpr().toLowerCase().contains("status"));
    }

    @Test
    @DisplayName("COUNT(DISTINCT t.c) 生成的编码不含 DISTINCT、不带空格")
    void distinctCountProducesCleanCode() {
        AggSampleVO withDistinct = AggSampleVO.builder()
                .channel("ir")
                .question("有多少个操作工报过工")
                .aggregation("COUNT(DISTINCT mf_work_report.operator_id)")
                .table("mf_work_report")
                .build();
        AggSampleVO second = AggSampleVO.builder()
                .channel("ir")
                .question("报工人数")
                .aggregation("COUNT(DISTINCT mf_work_report.operator_id)")
                .table("mf_work_report")
                .build();
        AggSampleVO third = AggSampleVO.builder()
                .channel("ir")
                .question("参与的工人有几个")
                .aggregation("COUNT(DISTINCT mf_work_report.operator_id)")
                .table("mf_work_report")
                .build();

        MetricMiningResultVO result = mine(List.of(withDistinct, second, third), emptyModel());

        assertEquals(1, result.getDrafts().size());
        String code = result.getDrafts().get(0).getCode();
        assertFalse(code.contains(" "), "编码不能含空格：" + code);
        assertFalse(code.toUpperCase().contains("DISTINCT"), "编码不能含 DISTINCT：" + code);
        assertEquals("cnt_mf_work_report_operator_id", code);
    }

    @Test
    @DisplayName("三段标识符（schema.表.列）的表名取前两段")
    void schemaQualifiedTableIsKeptInCode() {
        AggSampleVO one = AggSampleVO.builder()
                .channel("freeform")
                .question("q1")
                .aggregation("SUM(biz_demo.sales_order.qty)")
                .table("biz_demo.sales_order")
                .build();
        AggSampleVO two = AggSampleVO.builder()
                .channel("freeform")
                .question("q2")
                .aggregation("SUM(biz_demo.sales_order.qty)")
                .table("biz_demo.sales_order")
                .build();

        MetricMiningResultVO result = mine(List.of(one, two), emptyModel());

        assertEquals("sum_biz_demo_sales_order_qty", result.getDrafts().get(0).getCode());
    }
}
