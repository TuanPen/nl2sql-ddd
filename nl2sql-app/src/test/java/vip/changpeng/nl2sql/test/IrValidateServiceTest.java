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
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.PostRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.TimeRangeVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.types.common.SqlgenConstants;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** IR 校验责任链测试。 */
@SpringBootTest
class IrValidateServiceTest {

    @Resource
    private IIrValidateService irValidateService;

    // 模型准备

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
                .grain("一笔订单")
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
                .grain("一个客户")
                .queryable(true)
                .sensitive(false)
                .columns(List.of(
                        column("t_customer", "id", "客户号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_customer", "name", "客户名称", ColumnRoleEnumVO.DIM, "varchar"),
                        column("t_customer", "region", "区域", ColumnRoleEnumVO.DIM, "varchar")))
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

    private MetaMetricEntity metric(String code, String bizName, List<String> aliases, int priority) {
        return MetaMetricEntity.builder()
                .code(code)
                .bizName(bizName)
                .expr("SUM(amount)")
                .requires(List.of("t_order"))
                .caliber(MetricCaliberVO.of("订单金额合计", null))
                .aliases(aliases)
                .defaultTimeCol("t_order.created_at")
                .priority(priority)
                .build();
    }

    private SemanticModelAggregate model() {
        return new SemanticModelAggregate("erp",
                List.of(orderTable(), customerTable()),
                List.of(customerRelation()),
                List.of(
                        metric("order_amount", "订单金额", List.of("销售额", "营业额"), 10),
                        metric("refund_amount", "退款金额", List.of("退款额"), 10),
                        metric("order_count", "订单数", List.of("单量"), 5),
                        metric("gmv", "成交额", List.of("客单价金额"), 20),
                        metric("net_gmv", "净成交额", List.of("客单价金额"), 20)));
    }

    private IrValidateResultVO validate(QueryIRVO ir, String question) {
        return irValidateService.validate(ir, model(), question);
    }

    private boolean hasError(IrValidateResultVO result, String keyword) {
        return result.getIssues().stream()
                .anyMatch(issue -> issue.blocking()
                        && (issue.getMessage().contains(keyword)
                        || (issue.getHint() != null && issue.getHint().contains(keyword))));
    }

    // 指标

    @Test
    @DisplayName("指标不在语义层：报错并列出可用指标")
    void unknownMetricIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("sales_amt", null)));

        IrValidateResultVO result = validate(ir, "上月销售额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "不在语义层中"));
        assertTrue(result.getIssues().stream().anyMatch(
                issue -> issue.getHint() != null && issue.getHint().contains("order_amount")));
    }

    @Test
    @DisplayName("指标同义词命中，code 被替换成语义层真实编码")
    void metricAliasIsResolved() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("销售额", null)));

        IrValidateResultVO result = validate(ir, "看销售额");

        assertTrue(result.executable());
        assertEquals("order_amount", ir.getMetrics().get(0).getCode());
    }

    @Test
    @DisplayName("同义词最高优先级并列时拒绝猜，交上层澄清")
    void ambiguousMetricIsNotGuessed() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("客单价金额", null)));

        IrValidateResultVO result = validate(ir, "客单价金额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "多个口径相同优先级"));
    }

    @Test
    @DisplayName("别名含非法字符时丢弃别名而不是作废整条查询")
    void unsafeAliasIsDropped() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", "金额; DROP TABLE t_order")));

        IrValidateResultVO result = validate(ir, "看金额");

        assertTrue(result.executable());
        assertNull(ir.getMetrics().get(0).getAlias());
        assertEquals("order_amount", ir.getMetrics().get(0).outputName());
    }

    // 维度

    @Test
    @DisplayName("维度字段不存在：报错并提示可用维度")
    void unknownDimensionIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.unknown_col", null)));

        IrValidateResultVO result = validate(ir, "按未知列看金额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "不存在"));
    }

    @Test
    @DisplayName("外键维度自动展开成名称列：结果表才不会是一串客户号")
    void foreignKeyDimensionIsExpanded() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.customer_id", null)));

        IrValidateResultVO result = validate(ir, "按客户看金额");

        assertTrue(result.executable());
        assertEquals("t_customer.name", ir.getDimensions().get(0).getField());
        assertTrue(result.warnings().stream().anyMatch(text -> text.contains("外键")));
    }

    @Test
    @DisplayName("时间粒度非法：报错并清空该属性，避免把'季度'拼进 SQL")
    void invalidGrainIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "半年")));

        IrValidateResultVO result = validate(ir, "按半年看金额");

        assertFalse(result.executable());
        assertNull(ir.getDimensions().get(0).getGrain());
    }

    @Test
    @DisplayName("非数值列不能分档")
    void bucketOnTextColumnIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.status", null,
                List.of(new BigDecimal("1"), new BigDecimal("2")))));

        IrValidateResultVO result = validate(ir, "按状态分档");

        assertFalse(result.executable());
        assertTrue(hasError(result, "不是数值列"));
    }

    @Test
    @DisplayName("分档边界必须严格递增")
    void bucketBoundariesMustAscend() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_order.amount", null,
                List.of(new BigDecimal("1000"), new BigDecimal("100")))));

        IrValidateResultVO result = validate(ir, "按金额分档");

        assertFalse(result.executable());
        assertTrue(hasError(result, "严格递增"));
    }

    // 过滤

    @Test
    @DisplayName("WHERE 引用了不存在的列")
    void whereOnUnknownColumnIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setFilters(List.of(new FilterVO("t_order.ghost", "EQ", List.of("1"))));

        IrValidateResultVO result = validate(ir, "查金额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "不存在"));
    }

    @Test
    @DisplayName("列名写错时提示里要有真实列清单：只说「请使用已配置的列」，自愈只能再猜一次")
    void unknownColumnHintListsRealColumns() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setFilters(List.of(new FilterVO("t_customer.customer_type", "EQ", List.of("战略"))));

        IrValidateResultVO result = validate(ir, "战略客户有多少金额");

        assertFalse(result.executable());
        // 表名对、列名错是最常见的一种：提示必须把那张表的真实列摆出来
        assertTrue(hasError(result, "t_customer"),
                "提示要指向出错的表，模型才知道去哪张表找列");
        assertTrue(hasError(result, "name(客户名称)"),
                "字段名带业务名，模型才认得出「客户类型」其实叫「客户名称/区域」这几个");
        assertTrue(hasError(result, "region(区域)"), "同一张表的兄弟列要一并给出");
        assertFalse(hasError(result, "请使用语义层中已配置的列"),
                "旧文案等于没说，模型只能重新猜");
    }

    @Test
    @DisplayName("裸列名猜错时提示带全限定候选：模型多半只是忘了前缀")
    void bareUnknownColumnHintListsQualifiedCandidates() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("customer_name", null)));

        IrValidateResultVO result = validate(ir, "按客户名称看金额");

        // customer_name 在本模型里确实不存在，但包含 "name" 的列存在，此时要给出候选
        assertFalse(result.executable());
        assertTrue(hasError(result, "t_customer.name"), "裸列名要给全限定名候选，否则模型不知道写哪张表");
    }

    @Test
    @DisplayName("HAVING 只能引用指标输出列")
    void havingMustReferenceMetric() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setHaving(List.of(new FilterVO("t_order.amount", "GT", List.of("1000"))));

        IrValidateResultVO result = validate(ir, "金额大于1000");

        assertFalse(result.executable());
        assertTrue(hasError(result, "HAVING"));
    }

    @Test
    @DisplayName("不支持运算符时列出可用清单")
    void unknownOperatorIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setFilters(List.of(new FilterVO("t_order.status", "GOWTH", List.of("1"))));

        IrValidateResultVO result = validate(ir, "状态");

        assertFalse(result.executable());
        assertTrue(hasError(result, "IN"));
    }

    // 时间

    @Test
    @DisplayName("时间范围字段缺省时补默认时间列，相对时间归一为 ISO")
    void timeRangeIsNormalized() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setTimeRange(new TimeRangeVO(null, "今年", null));

        IrValidateResultVO result = validate(ir, "今年的销售额");

        assertTrue(result.executable());
        assertEquals("t_order.created_at", ir.getTimeRange().getField());
        assertEquals(LocalDate.now().withDayOfYear(1).toString(), ir.getTimeRange().getFrom());
    }

    @Test
    @DisplayName("开始时间晚于结束时间直接报错")
    void reversedTimeRangeIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setTimeRange(new TimeRangeVO("t_order.created_at", "2026-06-01", "2026-01-01"));

        IrValidateResultVO result = validate(ir, "6月到1月的金额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "晚于"));
    }

    // 后置算子与比例

    @Test
    @DisplayName("占比没有分组维度时报错，避免全列 100%")
    void shareWithoutDimensionIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("amount_share", null, null, new PostRefVO("RATIO_TO_TOTAL", "order_amount"))));

        IrValidateResultVO result = validate(ir, "各区域占比");

        assertFalse(result.executable());
        assertTrue(hasError(result, "分组维度"));
    }

    @Test
    @DisplayName("环比没有时间维度时报错：LAG 没有顺序只能用错")
    void momWithoutTimeDimensionIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("order_amount_mom", null, null, new PostRefVO("MOM", "order_amount"))));

        IrValidateResultVO result = validate(ir, "环比");

        assertFalse(result.executable());
        assertTrue(hasError(result, "时间维度"));
    }

    @Test
    @DisplayName("算子不认识时列出可用算子")
    void unknownPostOpIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("bad", null, null, new PostRefVO("GOWTH", "order_amount"))));

        IrValidateResultVO result = validate(ir, "增长");

        assertFalse(result.executable());
        assertTrue(hasError(result, "YOY"));
    }

    @Test
    @DisplayName("派生列名缺省时按源指标 + 后缀补，避免撞掉源指标那列")
    void derivedColumnNameIsGenerated() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("order_amount", null, null, new PostRefVO("MOM", "order_amount"))));
        ir.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));

        IrValidateResultVO result = validate(ir, "按月看环比");

        assertTrue(result.executable());
        assertEquals("order_amount_mom", ir.getMetrics().get(1).getCode());
    }

    @Test
    @DisplayName("比例分母不能是比例列")
    void ratioDenominatorCannotBeRatio() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(
                new MetricRefVO("order_amount", null),
                new MetricRefVO("refund_amount", null),
                new MetricRefVO("half_rate", null, List.of("order_amount", "refund_amount")),
                new MetricRefVO("bad_rate", null, List.of("order_amount", "half_rate"))));

        IrValidateResultVO result = validate(ir, "退款占订单比例");

        assertFalse(result.executable());
        assertTrue(hasError(result, "本身是比例列"));
    }

    // 排序与行数

    @Test
    @DisplayName("行数超上限被裁剪，语义是正确的但要让用户知道")
    void limitIsClamped() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setLimit(SqlgenConstants.MAX_LIMIT + 5000);

        IrValidateResultVO result = validate(ir, "查金额");

        assertTrue(result.executable());
        assertEquals(SqlgenConstants.MAX_LIMIT, ir.getLimit());
        assertTrue(result.warnings().stream().anyMatch(text -> text.contains("裁剪")));
    }

    @Test
    @DisplayName("走势问句推断按时间排序，排行问句推断按指标排序")
    void sortKeyIsInferredFromQuestion() {
        QueryIRVO trend = new QueryIRVO();
        trend.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        trend.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));
        validate(trend, "销售额的月度走势");
        assertTrue(trend.timeSorted());

        QueryIRVO ranking = new QueryIRVO();
        ranking.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ranking.setDimensions(List.of(new DimensionVO("t_order.created_at", "MONTH")));
        validate(ranking, "哪个月销售额最高");
        assertFalse(ranking.timeSorted());
    }

    @Test
    @DisplayName("没有时间粒度维度时，时间排序属性被取消")
    void sortByTimeWithoutGrainIsCleared() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("t_customer.region", null)));
        ir.setSortByTime(true);

        IrValidateResultVO result = validate(ir, "各区域金额");

        assertTrue(result.executable());
        assertFalse(ir.timeSorted());
        assertTrue(result.warnings().stream().anyMatch(text -> text.contains("时间排序无效")));
    }

    @Test
    @DisplayName("列表模式没有维度时报错")
    void listingWithoutDimensionIsRejected() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of());

        IrValidateResultVO result = validate(ir, "有哪些区域");

        assertFalse(result.executable());
        assertTrue(hasError(result, "至少给一个维度"));
    }

    @Test
    @DisplayName("空模型直接判为不可执行，不做无意义的逐条报错")
    void emptyModelAbandonsValidation() {
        IrValidateResultVO result = irValidateService.validate(
                new QueryIRVO("order_amount", List.of(), List.of(), null, null, null),
                new SemanticModelAggregate("empty", List.of(), List.of(), List.of()),
                "销售额");

        assertFalse(result.executable());
        assertTrue(hasError(result, "语义层为空"));
        assertNotNull(result.getLogs());
        assertEquals(1, result.getIssues().size());
    }

    @Test
    @DisplayName("IR 为空时返回不可执行结果而不是抛异常")
    void nullIrIsHandled() {
        IrValidateResultVO result = irValidateService.validate(null, model(), "销售额");

        assertFalse(result.executable());
        assertTrue(result.getIssues().stream().anyMatch(IrIssueVO::blocking));
    }
}
