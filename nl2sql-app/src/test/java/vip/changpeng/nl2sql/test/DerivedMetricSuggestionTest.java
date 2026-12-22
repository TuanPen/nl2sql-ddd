package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricSuggestionVO;
import vip.changpeng.nl2sql.domain.meta.service.impl.DerivedMetricSuggestionServiceImpl;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 从列结构推导比率指标（纯计算，不连库）。 */
class DerivedMetricSuggestionTest {

    private final DerivedMetricSuggestionServiceImpl service = new DerivedMetricSuggestionServiceImpl();

    private static MetaColumnEntity measure(String name, String bizName) {
        return MetaColumnEntity.builder()
                .name(name)
                .bizName(bizName)
                .role(ColumnRoleEnumVO.MEASURE)
                .build();
    }

    private static MetaTableEntity table(String name, MetaColumnEntity... columns) {
        return MetaTableEntity.builder()
                .name(name)
                .bizName(name)
                .columns(List.of(columns))
                .build();
    }

    private static SemanticModelAggregate model(MetaTableEntity table, MetaMetricEntity... metrics) {
        return new SemanticModelAggregate("erp", List.of(table), List.of(), List.of(metrics));
    }

    @Test
    @DisplayName("已知组合给出确定业务名，表达式带 NULLIF 与 *100.0")
    void knownPatternIsRecognized() {
        MetaTableEntity report = table("work_report",
                measure("qualified_qty", "合格数量"),
                measure("report_qty", "报工数量"));

        List<MetricSuggestionVO> out = service.suggest(model(report));

        assertEquals(1, out.size());
        MetricSuggestionVO one = out.get(0);
        assertTrue(one.isRecognized());
        assertEquals("报工合格率", one.getBizName());
        assertEquals("work_report_qualified_rate", one.getCode());
        assertTrue(one.getExpr().contains("NULLIF(SUM(work_report.report_qty), 0)"));
        assertTrue(one.getExpr().contains("* 100.0"));
        assertEquals("qualified_qty", one.getNumeratorColumn());
        assertEquals("report_qty", one.getDenominatorColumn());
    }

    @Test
    @DisplayName("只有一个度量列时推不出比率")
    void singleMeasureYieldsNothing() {
        MetaTableEntity one = table("orders", measure("amount", "金额"));

        assertTrue(service.suggest(model(one)).isEmpty());
    }

    @Test
    @DisplayName("结构像比率但组合没见过：给候选但标 recognized=false 并要求确认")
    void unknownCombinationIsFlagged() {
        MetaTableEntity exam = table("exam",
                measure("passed_qty", "通过数量"),
                measure("target_qty", "目标数量"));

        List<MetricSuggestionVO> out = service.suggest(model(exam));

        assertEquals(1, out.size());
        MetricSuggestionVO one = out.get(0);
        assertFalse(one.isRecognized());
        assertEquals("目标通过率", one.getBizName());
        assertTrue(one.getRationale().contains("需你确认"));
        assertTrue(one.getCaliberDesc().contains("待补"));
    }

    @Test
    @DisplayName("已有同表达式的指标不再建议")
    void existingExpressionIsSkipped() {
        MetaTableEntity report = table("work_report",
                measure("qualified_qty", "合格数量"),
                measure("report_qty", "报工数量"));
        MetaMetricEntity existing = MetaMetricEntity.builder()
                .code("qualified_rate")
                .expr("SUM(work_report.qualified_qty) * 100.0 / NULLIF(SUM(work_report.report_qty), 0)")
                .build();

        assertTrue(service.suggest(model(report, existing)).isEmpty());
    }

    @Test
    @DisplayName("语义层为空时返回空列表而不是抛异常")
    void emptyModelIsSafe() {
        assertTrue(service.suggest(null).isEmpty());
        assertTrue(service.suggest(new SemanticModelAggregate("erp", List.of(), List.of(), List.of()))
                .isEmpty());
    }
}
