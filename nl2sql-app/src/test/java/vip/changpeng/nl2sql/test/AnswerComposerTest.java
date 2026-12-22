package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AnswerVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.impl.AnswerComposerImpl;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 作答合成的验证：文案里的数字必须能在结果表里找到，措辞必须与数据形状匹配。 */
class AnswerComposerTest {

    private static final String QUESTION = "今年的销售总额是多少";

    private final AnswerComposerImpl composer = new AnswerComposerImpl();

    @Test
    @DisplayName("单值：千分位 + 单位，数字逐位可核对")
    void scalarKeepsExactValueAndUnit() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)), List.of());
        AnswerVO answer = compose(ir, result(List.of("order_amount"),
                List.of(List.of(new BigDecimal("29095891.46")))), confidenceRecall());

        assertEquals("销售总额为 29,095,891.46 元。", answer.getText());
        assertEquals(List.of("销售总额"), answer.getColumns());
    }

    @Test
    @DisplayName("率类指标 unit=% 且表达式已乘 100：文案不能再乘一次")
    void percentMetricIsNotMultipliedAgain() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("qualified_rate", null)), List.of());
        AnswerVO answer = compose(ir, result(List.of("qualified_rate"),
                List.of(List.of(new BigDecimal("98.5000")))), confidenceRecall());

        assertEquals("报工合格率为 98.5%。", answer.getText());
        assertFalse(answer.getText().contains("9850"), "94 年前的老 bug：率被二次乘 100");
    }

    @Test
    @DisplayName("占比列（0~1 比值）显示为百分数：值本身不带百分号")
    void shareColumnIsRenderedAsPercent() {
        QueryIRVO ir = ir(List.of(
                new MetricRefVO("order_amount_share", null, null,
                        new PostRefVO("RATIO_TO_TOTAL", "order_amount")),
                new MetricRefVO("order_amount", null)),
                List.of(new DimensionVO("md_customer.region", null)));
        AnswerVO answer = compose(ir, result(List.of("region", "order_amount_share"),
                List.of(List.of("华东", new BigDecimal("0.234500")))), confidenceRecall());

        assertTrue(answer.getText().contains("23.45%"), answer.getText());
        assertFalse(answer.getText().contains("0.2345"), "用户看到的应该是百分数");
    }

    @Test
    @DisplayName("比例派生列（行数÷订单数）不能按百分数显示")
    void ratioDerivedColumnIsNotPercent() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("lines_per_order", null,
                List.of("cnt_sd_sales_order_line", "cnt_sd_sales_order"))), List.of());
        AnswerVO answer = compose(ir, result(List.of("lines_per_order"),
                List.of(List.of(new BigDecimal("1.561000")))), confidenceRecall());

        assertEquals("销售订单行数量÷销售订单头数量为 1.561。", answer.getText());
        assertFalse(answer.getText().contains("%"), "1.56 表示'每单 1.56 行'，不是 156%");
    }

    @Test
    @DisplayName("分组降序说排名第一，升序必须说第一组")
    void groupingWordingFollowsDirection() {
        QueryIRVO desc = ir(List.of(new MetricRefVO("order_amount", null)),
                List.of(new DimensionVO("md_customer.region", null)));
        AnswerVO down = compose(desc, result(List.of("region", "order_amount"),
                List.of(List.of("华东", new BigDecimal("100")), List.of("华北", new BigDecimal("50")))),
                confidenceRecall());
        assertTrue(down.getText().contains("排名第一"), down.getText());
        assertTrue(down.getText().contains("「华东」"), down.getText());

        QueryIRVO asc = ir(List.of(new MetricRefVO("order_amount", null)),
                List.of(new DimensionVO("md_customer.region", null)));
        asc.setOrderBy("ASC");
        AnswerVO up = compose(asc, result(List.of("region", "order_amount"),
                List.of(List.of("华北", new BigDecimal("50")), List.of("华东", new BigDecimal("100")))),
                confidenceRecall());
        assertTrue(up.getText().contains("第一组"), up.getText());
        assertFalse(up.getText().contains("排名第一"),
                "升序时第一行是金额最小的那一组，写'排名第一'会自相矛盾");
    }

    @Test
    @DisplayName("时间序列：最高最低按数值找，不是首末行")
    void timeSeriesFindsRealPeakAndTrough() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)),
                List.of(new DimensionVO("sd_sales_order.order_date", "MONTH")));
        ir.setSortByTime(true);
        AnswerVO answer = compose(ir, result(List.of("dt_month", "order_amount"),
                List.of(List.of("2026-01", new BigDecimal("10")),
                        List.of("2026-02", new BigDecimal("30")),
                        List.of("2026-03", new BigDecimal("20")))), confidenceRecall());

        String text = answer.getText();
        assertTrue(text.contains("共 3 个月"), text);
        assertTrue(text.contains("最高的是 2026-02（30 元）"), text);
        assertTrue(text.contains("最低的是 2026-01（10 元）"), text);
        assertFalse(text.contains("排名第一"), "走势问句不是排行榜");
    }

    @Test
    @DisplayName("空结果：说清查了什么条件，且枚举值翻回中文")
    void emptyResultExplainsAppliedConditions() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)), List.of());
        ir.setFilters(List.of(new FilterVO("sd_sales_order.order_status", "EQ", List.of("4"))));

        AnswerVO answer = compose(ir, result(List.of("order_amount"), List.of()), confidenceRecall());

        String text = answer.getText();
        assertTrue(text.startsWith("没有查询到符合条件的数据"), text);
        assertTrue(text.contains("含税金额，不含取消订单"), "口径要用人话，不是指标名: " + text);
        assertTrue(text.contains("订单状态 = 已发货"), text);
        assertFalse(text.contains("order_status"), "对用户不能说列名");
        assertFalse(text.contains(" EQ "), "对用户不能说算子编码");
    }

    @Test
    @DisplayName("空集上 SUM 返回一行 NULL：按空结果说，不能写成'金额为 -'")
    void nullRowIsTreatedAsEmpty() {
        List<Object> nullRow = new ArrayList<>();
        nullRow.add(null);
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)), List.of());

        AnswerVO answer = compose(ir, result(List.of("order_amount"), List.of(nullRow)),
                confidenceRecall());

        assertTrue(answer.getText().startsWith("没有查询到符合条件的数据"), answer.getText());
    }

    @Test
    @DisplayName("召回置信不足：不作答，转澄清并给出候选业务对象")
    void lowConfidenceAsksInsteadOfAnswering() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)), List.of());
        RecallResultVO low = new RecallResultVO(List.of("sd_sales_order"), List.of(), true,
                "dashscope", false, false, false, List.of());

        AnswerVO answer = compose(ir, result(List.of("order_amount"),
                List.of(List.of(new BigDecimal("100")))), low);

        assertTrue(answer.isClarifying(), "低置信时不能直接给数字");
        assertFalse(answer.getClarify().isEmpty());
        assertTrue(answer.getClarify().get(0).getOptions().contains("销售订单"),
                "候选里应当有它勉强召回到的那张表: " + answer.getClarify().get(0).getOptions());
    }

    @Test
    @DisplayName("通道 B：带假设与来源提示，但不套 A 的句式")
    void freeformDisclosesAssumptionsWithoutIrTemplates() {
        AskOutcomeVO outcome = AskOutcomeVO.builder()
                .status(AskStatusEnumVO.ANSWERED)
                .channel(AskChannelEnumVO.FREEFORM)
                .result(result(List.of("avg_lines"), List.of(List.of(new BigDecimal("1.56")))))
                .labels(Map.of("avg_lines", "平均订单行数"))
                .assumptions(List.of("不按订单状态过滤", "不限下单日期"))
                .reasoning("订单行数除以订单头数")
                .build();

        AnswerVO answer = composer.compose(AnswerRequestVO.builder()
                .question(QUESTION).model(model()).outcome(outcome).build());

        String text = answer.getText();
        assertTrue(text.contains("平均订单行数为 1.56"), text);
        assertTrue(text.contains("不按订单状态过滤") && text.contains("不限下单日期"),
                "假设必须逐条摆出来，否则用户无法判断数字口径");
        assertTrue(text.contains("口径未经语义层确认"), "B 的答案必须自带来源提示");
        assertFalse(text.contains("排名第一"), "A 的句式不能漏进 B");
        assertEquals(AskChannelEnumVO.FREEFORM, answer.getChannel());
    }

    @Test
    @DisplayName("拒答与失败：给出可行动的说明，不是空白")
    void refusedAndFailedHaveDistinctWording() {
        AnswerVO refused = composer.compose(AnswerRequestVO.builder().question(QUESTION).model(model())
                .outcome(AskOutcomeVO.builder().status(AskStatusEnumVO.REFUSED)
                        .channel(AskChannelEnumVO.NONE)
                        .result(QueryResultVO.empty())
                        .unsupported("客户档案中没有「行业」字段").build()).build());
        assertTrue(refused.getText().contains("客户档案中没有「行业」字段"), refused.getText());

        AnswerVO failed = composer.compose(AnswerRequestVO.builder().question(QUESTION).model(model())
                .outcome(AskOutcomeVO.builder().status(AskStatusEnumVO.FAILED)
                        .channel(AskChannelEnumVO.IR)
                        .result(QueryResultVO.empty()).build()).build());
        assertTrue(failed.getText().contains("没能完成查询"), failed.getText());
    }

    @Test
    @DisplayName("澄清卡：把 B 的问题原样转成前端可渲染的结构")
    void clarifyFromOutcomeIsPassedThrough() {
        FreeformClarifyVO question = FreeformClarifyVO.builder()
                .id("q1").question("按订单头金额还是明细金额？").build();
        AskOutcomeVO outcome = AskOutcomeVO.builder()
                .status(AskStatusEnumVO.CLARIFY)
                .channel(AskChannelEnumVO.FREEFORM)
                .result(QueryResultVO.empty())
                .clarify(List.of(question))
                .build();

        AnswerVO answer = composer.compose(AnswerRequestVO.builder()
                .question(QUESTION).model(model()).outcome(outcome).build());

        assertTrue(answer.isClarifying());
        assertEquals(1, answer.getClarify().size());
        assertTrue(answer.getText().contains("按订单头金额还是明细金额"));
    }

    @Test
    @DisplayName("表头中文名：时间维度带粒度后缀，指标用业务名")
    void columnHeadersAreLocalized() {
        QueryIRVO ir = ir(List.of(new MetricRefVO("order_amount", null)),
                List.of(new DimensionVO("sd_sales_order.order_date", "MONTH")));
        ir.setSortByTime(true);
        AnswerVO answer = compose(ir, result(List.of("dt_month", "order_amount"),
                List.of(List.of("2026-01", new BigDecimal("1")))), confidenceRecall());

        assertEquals("下单日期（按月）", answer.getLabels().get("dt_month"));
        assertEquals("销售总额", answer.getLabels().get("order_amount"));
        assertEquals(List.of("下单日期（按月）", "销售总额"), answer.getColumns());
    }

    // ── 构造辅助 ──────────────────────────────────────────────────────────

    private AnswerVO compose(QueryIRVO ir, QueryResultVO result, RecallResultVO recall) {
        AskOutcomeVO outcome = AskOutcomeVO.builder()
                .status(result.hasNoData() ? AskStatusEnumVO.EMPTY : AskStatusEnumVO.ANSWERED)
                .channel(AskChannelEnumVO.IR)
                .ir(ir)
                .result(result)
                .recall(recall)
                .build();
        return composer.compose(AnswerRequestVO.builder()
                .question(QUESTION).model(model()).outcome(outcome).build());
    }

    private QueryIRVO ir(List<MetricRefVO> metrics, List<DimensionVO> dims) {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(metrics);
        ir.setDimensions(dims);
        return ir;
    }

    private QueryResultVO result(List<String> columns, List<List<Object>> rows) {
        return new QueryResultVO(columns, rows, false, 5L, List.of());
    }

    private RecallResultVO confidenceRecall() {
        return new RecallResultVO(List.of("sd_sales_order"), List.of(), true, "dashscope",
                false, false, true, List.of());
    }

    private SemanticModelAggregate model() {
        MetaColumnEntity date = MetaColumnEntity.builder()
                .tableName("sd_sales_order").name("order_date").bizName("下单日期")
                .role(ColumnRoleEnumVO.TIME).dataType("date").queryable(true).sensitive(false)
                .build();
        Map<String, String> statusOptions = new LinkedHashMap<>();
        statusOptions.put("1", "草稿");
        statusOptions.put("4", "已发货");
        MetaColumnEntity status = MetaColumnEntity.builder()
                .tableName("sd_sales_order").name("order_status").bizName("订单状态")
                .role(ColumnRoleEnumVO.ENUM).dataType("int").queryable(true).sensitive(false)
                .options(statusOptions).build();
        MetaTableEntity order = MetaTableEntity.builder()
                .name("sd_sales_order").bizName("销售订单").grain("一张订单")
                .queryable(true).sensitive(false).columns(List.of(date, status)).build();

        MetaColumnEntity region = MetaColumnEntity.builder()
                .tableName("md_customer").name("region").bizName("地区")
                .role(ColumnRoleEnumVO.DIM).dataType("varchar").queryable(true).sensitive(false)
                .build();
        MetaTableEntity customer = MetaTableEntity.builder()
                .name("md_customer").bizName("客户档案").grain("一个客户")
                .queryable(true).sensitive(false).columns(List.of(region)).build();

        MetaMetricEntity amount = MetaMetricEntity.builder()
                .code("order_amount").bizName("销售总额").unit("元")
                .expr("SUM(sd_sales_order.total_amount)").requires(List.of("sd_sales_order"))
                .caliber(MetricCaliberVO.of("含税金额，不含取消订单", null)).build();
        MetaMetricEntity rate = MetaMetricEntity.builder()
                .code("qualified_rate").bizName("报工合格率").unit("%")
                .expr("SUM(qualified_qty) * 100.0 / NULLIF(SUM(report_qty), 0)")
                .requires(List.of("mf_work_report")).build();
        MetaMetricEntity lineCount = MetaMetricEntity.builder()
                .code("cnt_sd_sales_order_line").bizName("销售订单行数量").unit("行")
                .expr("COUNT(DISTINCT sd_sales_order_line.id)")
                .requires(List.of("sd_sales_order_line")).build();
        MetaMetricEntity orderCount = MetaMetricEntity.builder()
                .code("cnt_sd_sales_order").bizName("销售订单头数量").unit("单")
                .expr("COUNT(DISTINCT sd_sales_order.id)")
                .requires(List.of("sd_sales_order")).build();

        return new SemanticModelAggregate("t100_erp", List.of(order, customer), List.of(),
                List.of(amount, rate, lineCount, orderCount));
    }
}
