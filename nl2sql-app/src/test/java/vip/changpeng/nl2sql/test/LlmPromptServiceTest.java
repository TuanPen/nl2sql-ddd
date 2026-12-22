package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.AnswerPromptStrategy;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IPromptStrategy;
import vip.changpeng.nl2sql.domain.llm.service.prompt.HealPromptStrategy;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.infrastructure.adapter.port.OfflineLlmPort;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 提示词分层测试。 */
class LlmPromptServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 15);

    // 模型

    private MetaColumnEntity column(String table, String name, String bizName, ColumnRoleEnumVO role) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName).dataType("varchar").role(role)
                .queryable(true).sensitive(false).build();
    }

    private SemanticModelAggregate model() {
        MetaTableEntity order = MetaTableEntity.builder()
                .name("t_order").bizName("订单").queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "amount", "金额", ColumnRoleEnumVO.MEASURE),
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM),
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME),
                        column("t_order", "customer_id", "客户ID", ColumnRoleEnumVO.FK)))
                .build();
        MetaTableEntity customer = MetaTableEntity.builder()
                .name("t_customer").bizName("客户").queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_customer", "name", "客户名称", ColumnRoleEnumVO.DIM),
                        column("t_customer", "id", "主键", ColumnRoleEnumVO.ID)))
                .build();
        MetaMetricEntity amount = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order")).unit("元")
                .caliber(MetricCaliberVO.of("已支付订单金额合计", "t_order.status = 'PAID'"))
                .aliases(List.of("销售额")).defaultTimeCol("t_order.created_at")
                .build();
        MetaMetricEntity count = MetaMetricEntity.builder()
                .code("order_count").bizName("订单量").expr("COUNT(DISTINCT t_order.id)")
                .requires(List.of("t_order")).unit("笔").build();
        MetaRelationEntity relation = MetaRelationEntity.builder()
                .leftTable("t_order").leftColumn("customer_id")
                .rightTable("t_customer").rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE).build();
        return new SemanticModelAggregate("erp", List.of(order, customer), List.of(relation),
                List.of(amount, count));
    }

    private RecallResultVO recall(boolean scopeTooWide, boolean withMetric) {
        List<RecallHitVO> hits = new java.util.ArrayList<>();
        hits.add(RecallHitVO.builder().refKey("t_order").chunkType(ChunkTypeEnumVO.TABLE)
                .score(1.0).matchedBy("keyword").build());
        hits.add(RecallHitVO.builder().refKey("t_customer.name").chunkType(ChunkTypeEnumVO.COLUMN)
                .score(0.5).matchedBy("vector").build());
        hits.add(RecallHitVO.builder().refKey("t_order.customer_id").chunkType(ChunkTypeEnumVO.COLUMN)
                .score(0.5).matchedBy("vector").build());
        if (withMetric) {
            hits.add(RecallHitVO.builder().refKey("order_amount").chunkType(ChunkTypeEnumVO.METRIC)
                    .score(1.0).matchedBy("keyword").build());
        }
        return new RecallResultVO(List.of("t_order", "t_customer"), hits, true, "hash",
                false, scopeTooWide, true, List.of());
    }

    private PromptPairVO render(PromptLayoutEnumVO layout, PromptSceneEnumVO scene,
                                RecallResultVO recall) {
        PromptServiceImpl service = new PromptServiceImpl(
                List.of(new IrPromptStrategy(layout), new AnswerPromptStrategy(),
                        new HealPromptStrategy(new IrPromptStrategy(layout))));
        return service.build(PromptContextVO.builder()
                .scene(scene).question("上个月销售额是多少").model(model()).recall(recall)
                .today(TODAY).build());
    }

    private PromptPairVO render(PromptSceneEnumVO scene, RecallResultVO recall) {
        PromptServiceImpl service = new PromptServiceImpl(
                List.of(new IrPromptStrategy(PromptLayoutEnumVO.LEGACY), new AnswerPromptStrategy()));
        return service.build(PromptContextVO.builder()
                .scene(scene).question("上个月销售额是多少").model(model()).recall(recall)
                .today(TODAY).build());
    }

    // 用例

    @Test
    @DisplayName("日期只在用户段：系统段必须逐字稳定，否则 prompt 缓存前缀失效")
    void dateStaysInUserTurn() {
        PromptPairVO first = render(PromptSceneEnumVO.ASK_IR, recall(false, true));
        PromptPairVO second = render(PromptSceneEnumVO.ASK_IR, recall(false, true));

        assertEquals(first.getSystem(), second.getSystem(), "同一上下文两次渲染的系统段必须完全一致");
        assertFalse(first.getSystem().contains("2026-03-15"), "系统段里不能出现具体日期");
        assertTrue(first.getUser().contains("2026-03-15"), "用户段要带业务日期");
        assertTrue(first.getUser().contains("上个月销售额是多少"));
    }

    @Test
    @DisplayName("ID / 外键列不进 prompt：模型看到 *_id 就会拿来分组")
    void idAndForeignKeyColumnsAreHidden() {
        String system = render(PromptSceneEnumVO.ASK_IR, recall(false, true)).getSystem();
        // 只看【可用字段】段：外键出现在【表关联】段是应该的，那是给编译器用的信息
        String fields = system.substring(system.indexOf("【可用字段】"));

        assertFalse(fields.contains("t_order.customer_id"), "外键列不该出现在可用字段里");
        assertFalse(fields.contains("t_customer.id"), "主键列不该出现在可用字段里");
        assertTrue(fields.contains("t_customer.name"), "业务名称列必须出现");
        // 关联关系仍要给出：JOIN 由编译器推导，模型只需要知道"这两张表能连"
        assertTrue(system.contains("t_order.customer_id = t_customer.id"), "关联关系不能一起被过滤掉");
    }

    @Test
    @DisplayName("召回指标给口径，未召回指标只给 code 与别名，防止模型拿别的指标凑答案")
    void recalledMetricCarriesCaliberAndOthersOnlyIndex() {
        String system = render(PromptSceneEnumVO.ASK_IR, recall(false, true)).getSystem();

        assertTrue(system.contains("order_amount"), "召回的指标要出现");
        assertTrue(system.contains("已支付订单金额合计"), "口径要写进 prompt");
        assertTrue(system.contains("本域其他指标索引"), "未召回指标要有索引段");
        assertTrue(system.contains("order_count"), "索引段要列出其他指标");
    }

    @Test
    @DisplayName("范围过宽时必须明确要求拒答，否则模型面对空字段列表会编列名")
    void wideScopeAsksForRefusal() {
        String system = render(PromptSceneEnumVO.ASK_IR, recall(true, false)).getSystem();

        assertTrue(system.contains("没能收敛到具体业务对象"));
        assertTrue(system.contains("unsupported"));
    }

    @Test
    @DisplayName("没召回任何指标时要说清「不是答不了」，否则列表类问句也会被判无解")
    void emptyMetricRecallsAreExplained() {
        String system = render(PromptSceneEnumVO.ASK_IR, recall(false, false)).getSystem();

        assertTrue(system.contains("本次召回没有命中任何指标"));
        assertTrue(system.contains("metric=null"), "要指出无统计口径时输出列表查询");
    }

    @Test
    @DisplayName("作答场景看不到表结构：看到字段它就开始解释字段而不是回答问题")
    void answerSceneHasNoSchema() {
        String system = render(PromptSceneEnumVO.ANSWER, recall(false, true)).getSystem();

        assertFalse(system.contains("t_order"), "作答 prompt 里不该出现表名");
        assertTrue(system.contains("空"), "必须说清空结果与 0 的区别");
    }

    @Test
    @DisplayName("split 布局：数据段整体移到用户段，系统段不再随召回变化")
    void splitLayoutMovesDataToUser() {
        PromptPairVO legacy = render(PromptLayoutEnumVO.LEGACY, PromptSceneEnumVO.ASK_IR,
                recall(false, true));
        PromptPairVO split = render(PromptLayoutEnumVO.SPLIT, PromptSceneEnumVO.ASK_IR,
                recall(false, true));

        assertTrue(legacy.getSystem().contains("【可用指标】"), "legacy 的数据段在系统段");
        assertFalse(split.getSystem().contains("【可用指标】"), "split 的系统段不该有数据段");
        assertTrue(split.getSystem().contains("【数据说明】"), "必须告诉模型往下看用户消息");
        assertTrue(split.getUser().contains("【可用指标】"), "split 的数据段在用户段");
        assertTrue(split.getUser().contains("【可用字段】"), "字段也要在用户段");
        // 问题放最后：数据段在前，模型读完数据立刻看到问题
        assertTrue(split.getUser().lastIndexOf("问题：") > split.getUser().indexOf("【可用指标】"),
                "问题应该在数据段之后");
        // 系统段变短是 split 的全部目的：稳定前缀占比更高
        assertTrue(split.getSystem().length() < legacy.getSystem().length(),
                "split 系统段应更短: " + split.getSystem().length() + " vs " + legacy.getSystem().length());
    }

    @Test
    @DisplayName("split 布局下两个不同召回的系统段完全相同：这才是缓存能命中的前提")
    void splitSystemIsStableAcrossRecalls() {
        PromptPairVO first = render(PromptLayoutEnumVO.SPLIT, PromptSceneEnumVO.ASK_IR,
                recall(false, true));
        PromptPairVO second = render(PromptLayoutEnumVO.SPLIT, PromptSceneEnumVO.ASK_IR,
                recall(true, false));

        assertEquals(first.getSystem(), second.getSystem(),
                "召回变了系统段还不能变，否则 split 的收益等于零");
    }

    @Test
    @DisplayName("场景没有策略时直接失败：静默降级成空 prompt 等于让模型自由发挥")
    void missingStrategyFailsFast() {
        PromptServiceImpl service = new PromptServiceImpl(List.of(new IrPromptStrategy(PromptLayoutEnumVO.LEGACY)));

        assertThrows(IllegalStateException.class, () -> service.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.HEAL).question("x").model(model())
                .recall(recall(false, true)).today(TODAY).build()));
        assertFalse(service.supports(PromptSceneEnumVO.ANSWER));
        assertTrue(service.supports(PromptSceneEnumVO.ASK_IR));
    }

    @Test
    @DisplayName("同一场景注册两个策略必须启动失败：否则用哪个取决于注入顺序")
    void duplicateSceneFailsFast() {
        IPromptStrategy duplicate = new IrPromptStrategy(PromptLayoutEnumVO.LEGACY);

        assertThrows(IllegalStateException.class,
                () -> new PromptServiceImpl(List.of(new IrPromptStrategy(PromptLayoutEnumVO.LEGACY), duplicate)));
    }

    @Test
    @DisplayName("离线桩不编答案：结构化请求一律拒答，文本请求说明未接入")
    void offlinePortRefusesInsteadOfFabricating() {
        OfflineLlmPort port = new OfflineLlmPort();

        LlmResponseVO json = port.complete(LlmRequestVO.json(
                List.of(vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO.user("销售额"))));
        assertTrue(json.getContent().contains("unsupported"));
        assertFalse(port.realModel());
        // 逐次标记来源：Key 失效静默降级时，这是唯一能区分"模型答的"和"桩答的"的地方
        assertEquals(vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO.STUB,
                json.getOrigin());
        assertEquals(0.0D, json.cachedRatio(), "桩没有服务端缓存");

        LlmResponseVO text = port.complete(LlmRequestVO.text(
                List.of(vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO.user("销售额"))));
        assertTrue(text.getContent().contains("未接入对话模型"));

        StringBuilder streamed = new StringBuilder();
        port.stream(LlmRequestVO.text(List.of(
                vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO.user("x"))), streamed::append);
        assertFalse(streamed.isEmpty(), "流式也要把内容推出去，否则界面一片空白");
    }
}
