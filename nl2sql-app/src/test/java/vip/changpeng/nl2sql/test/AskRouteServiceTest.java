package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IQueryExecutePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskChannelEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskObservationVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AssumptionPatchVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryOptionsVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.ask.service.IFreeformService;
import vip.changpeng.nl2sql.domain.ask.service.IIrPlanService;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.ask.service.IResultMaskService;
import vip.changpeng.nl2sql.domain.ask.service.impl.AskRouteServiceImpl;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.datasource.model.valobj.DatasourceStatusEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.CompiledSqlVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 路由判据的单元测试：A/B 的 选择 本身是本次交付物，不是实现细节。 */
class AskRouteServiceTest {

    private static final String QUESTION = "今年的销售总额是多少";

    private final FakePlanService planService = new FakePlanService();

    private final FakeFreeformService freeformService = new FakeFreeformService();

    private final FakeCompileService compileService = new FakeCompileService();

    private final FakeExecutePort executePort = new FakeExecutePort();

    private final FakeMaskService maskService = new FakeMaskService();

    /** 计划暂存的桩：本测试只验编排的通道判据，不验暂存。 */
    private final FakePlanStore planStore = new FakePlanStore();

    /** 强制走 B 时召回要自己取（A 不跑） */
    private final FakeRecallService recallService = new FakeRecallService();

    private final IAskRouteService router = new AskRouteServiceImpl(planService, freeformService,
            compileService, executePort, maskService, planStore, recallService);

    @Test
    @DisplayName("A 有数据时不碰 B：语义层口径可信度高于模型现场写的 SQL")
    void answersWithIrAndNeverTouchesFreeform() {
        planService.response = planWithIr(recall());
        executePort.enqueue(rows("29095891.46"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.ANSWERED, outcome.getStatus());
        assertEquals(AskChannelEnumVO.IR, outcome.getChannel());
        assertEquals(0, freeformService.calls, "A 答出来了就不该再调模型");
        assertEquals("29095891.46", outcome.getResult().getRows().get(0).get(0).toString());
        assertTrue(outcome.getResult().masked(), "结果必须经过脱敏");
    }

    @Test
    @DisplayName("观测快照带出 token、自愈轮次与语义层指纹")
    void observationCarriesUsageAndHealRounds() {
        planService.response = IrPlanVO.builder()
                .ir(new QueryIRVO())
                .recall(recall())
                .healRounds(2)
                .semanticDigest("digest-1")
                .usage(usage(100, 20, 60))
                .notes(List.of("自愈 2 轮后通过"))
                .build();
        executePort.enqueue(rows("1"));

        AskOutcomeVO outcome = router.ask(request());

        AskObservationVO observation = outcome.getObservation();
        assertNotNull(observation, "有模型调用的问答必须带观测快照，否则日志里没有 token");
        assertEquals(100, observation.getPromptTokens());
        assertEquals(20, observation.getCompletionTokens());
        assertEquals(60, observation.getCachedTokens());
        assertEquals(2, observation.getHealRounds(),
                "轮次要带出来：自愈成功率 = 轮次 > 0 且最终可执行，靠它算");
        assertEquals("digest-1", observation.getSemanticDigest(),
                "语义层版本要带出来，否则答错率无法按版本对比");
    }

    @Test
    @DisplayName("A 失败也烧了 token：观测要累加两条通道，不能只记 B")
    void observationSumsBothChannels() {
        planService.response = IrPlanVO.builder()
                .recall(recall())
                .refused(true)
                .unsupported("客户档案中没有行业字段")
                .healRounds(1)
                .semanticDigest("digest-2")
                .usage(usage(100, 20, 60))
                .notes(List.of("通道 A 拒答"))
                .build();
        freeformService.outcome = freeformSql("select 1", usage(50, 10, 0));
        executePort.enqueue(rows("5"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        AskObservationVO observation = outcome.getObservation();
        assertEquals(150, observation.getPromptTokens(),
                "A 失败也花了 100 个输入 token，只记 B 会把兜底路径的成本算少一半");
        assertEquals(30, observation.getCompletionTokens());
        assertEquals(60, observation.getCachedTokens());
        assertEquals(1, observation.getHealRounds());
    }

    @Test
    @DisplayName("A 查得到但没有数据：返回空结果，不降级到 B")
    void emptyResultIsAnAnswerNotAFreeformTrigger() {
        planService.response = planWithIr(recall());
        executePort.enqueue(empty());

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.EMPTY, outcome.getStatus());
        assertEquals(AskChannelEnumVO.IR, outcome.getChannel());
        assertEquals(0, freeformService.calls,
                "让 B 覆盖一个已经核实过的空结果，等于用没人复核的 SQL 推翻它");
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("不降级到通道 B")),
                "必须留下「为什么没试 B」的痕迹: " + outcome.getNotes());
    }

    @Test
    @DisplayName("聚合查询在空集上返回一行 NULL：也算空结果，不能算作答")
    void nullAggregateRowCountsAsEmpty() {
        planService.response = planWithIr(recall());
        // SUM 对空集的返回：有列、有一行、值是 null
        executePort.enqueue(new QueryResultVO(List.of("amount"), List.of(
                java.util.Arrays.asList((Object) null)), false, 3L, List.of()));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.EMPTY, outcome.getStatus(),
                "只看 rowCount 会把它当'有数据'，空结果率永远是 0");
        assertEquals(0, freeformService.calls);
    }

    @Test
    @DisplayName("A 拒答时自动降级 B，并把假设带进结果")
    void refusedPlanFallsBackToFreeform() {
        planService.response = planRefused("客户档案中没有行业字段");
        freeformService.outcome = freeformSql("select 1", List.of("按地区代替行业"));
        executePort.enqueue(rows("42"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.ANSWERED, outcome.getStatus());
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        assertEquals(1, freeformService.calls);
        assertEquals(List.of("按地区代替行业"), outcome.getAssumptions(),
                "B 替用户做的假设必须能透出，否则用户不知道数字是按什么算的");
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("通道 A 拒答")));
    }

    @Test
    @DisplayName("A 校验不通过（非拒答）同样降级 B")
    void invalidIrFallsBackToFreeform() {
        planService.response = planNotExecutable();
        freeformService.outcome = freeformSql("select 1", List.of());
        executePort.enqueue(rows("1"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("未产出可执行计划")));
    }

    @Test
    @DisplayName("A 执行语法错误可以试 B：换一条 SQL 可能跑得通")
    void syntaxErrorFallsBackToFreeform() {
        planService.response = planWithIr(recall());
        executePort.enqueue(new AppException("syntax", "Unknown column 'status'", "检查列名"));
        freeformService.outcome = freeformSql("select 1", List.of());
        executePort.enqueue(rows("7"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.ANSWERED, outcome.getStatus());
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        assertEquals(2, executePort.calls, "A 与 B 各执行一次");
        assertEquals(0, planService.invalidateCalls,
                "执行阶段失败是数据源/列名的问题，计划已编译成功，不该淘汰缓存");
    }

    @Test
    @DisplayName("编译阶段就失败：淘汰计划缓存，不让同一问句永久命中坏计划")
    void compileFailureEvictsPlanCache() {
        planService.response = planWithIr(recall());
        compileService.compileFails = true;
        freeformService.outcome = freeformSql("select 1", List.of());
        executePort.enqueue(rows("7"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(1, planService.invalidateCalls,
                "校验通过 ≠ 编译得出 SQL；命中路径的复验不编译，留着坏计划就会一直 500");
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel(), "本次问答照常降级到 B");
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("已清除")),
                outcome.getNotes().toString());
    }

    @Test
    @DisplayName("权限错误不降级：B 用同一个只读账号，必然同样失败")
    void permissionErrorDoesNotBurnAFreeformCall() {
        planService.response = planWithIr(recall());
        executePort.enqueue(new AppException("permission", "该账号无权读取 sd_sales_order"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.FAILED, outcome.getStatus());
        assertEquals(0, freeformService.calls,
                "权限问题换 SQL 解决不了，降级只是让用户多等一次模型调用");
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("不降级到通道 B")));
    }

    @Test
    @DisplayName("B 跳过时回落到 A 的拒答原因，而不是一句「系统没能回答」")
    void skippedFreeformKeepsTheRefusalReason() {
        planService.response = planRefused("客户档案中没有行业字段");
        freeformService.outcome = FreeformOutcomeVO.skipped(List.of("召回为空，没有可写的表"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.REFUSED, outcome.getStatus());
        assertEquals(AskChannelEnumVO.NONE, outcome.getChannel());
        assertEquals("客户档案中没有行业字段", outcome.getUnsupported(),
                "语义层缺什么是可执行的答案，比笼统的失败有用");
        assertTrue(outcome.getNotes().contains("召回为空，没有可写的表"), "B 跳过的原因要一并带出");
    }

    @Test
    @DisplayName("B 要澄清时原样透出问题，而不是当成失败")
    void freeformClarifySurfaces() {
        planService.response = planRefused("语义层没有这个指标");
        freeformService.outcome = FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.CLARIFY)
                .clarify(List.of(FreeformClarifyVO.builder()
                        .id("q1").question("按订单头金额还是明细金额？").build()))
                .clarifyRound(1)
                .build();

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.CLARIFY, outcome.getStatus());
        assertEquals(1, outcome.getClarify().size());
        assertFalse(outcome.getClarify().get(0).getQuestion().isBlank());
    }

    @Test
    @DisplayName("B 的 SQL 执行失败：如实说明试过了，并回到 A 的拒答")
    void freeformExecutionFailureFallsBackToRefusal() {
        planService.response = planRefused("语义层没有这个指标");
        freeformService.outcome = freeformSql("select bad", List.of());
        executePort.enqueue(new AppException("syntax", "Unknown column 'bad'"));

        AskOutcomeVO outcome = router.ask(request());

        assertEquals(AskStatusEnumVO.REFUSED, outcome.getStatus());
        assertEquals("语义层没有这个指标", outcome.getUnsupported());
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("通道 B 的 SQL 执行失败")),
                "试过但失败，与根本没试，对用户是两件事: " + outcome.getNotes());
    }

    @Test
    @DisplayName("一次性接口没有澄清出口：userAvailable=false 必须传到 B")
    void userAvailableIsForwardedToFreeform() {
        planService.response = planRefused("语义层没有这个指标");
        freeformService.outcome = freeformSql("select 1", List.of("按常用口径"));
        executePort.enqueue(rows("1"));

        router.ask(AskRequestVO.builder()
                .question(QUESTION).model(model()).datasource(datasource())
                .tenantId(100L).userAvailable(false).build());

        assertNotNull(freeformService.lastRequest);
        assertFalse(freeformService.lastRequest.isUserAvailable(),
                "不告诉 B「没人可问」，它会返回一张没有答案出口的澄清卡");
    }

    @Test
    @DisplayName("方言判断不出来时直接失败，不回退 PG")
    void unknownDialectFailsInsteadOfGuessing() {
        planService.response = planWithIr(recall());

        AskOutcomeVO outcome = router.ask(AskRequestVO.builder()
                .question(QUESTION).model(model())
                .datasource(datasource("jdbc:oracle:thin:@localhost:1521:orcl"))
                .tenantId(100L).build());

        assertEquals(AskStatusEnumVO.FAILED, outcome.getStatus());
        assertEquals(0, planService.calls, "方言都没确定，不该白跑一次模型");
        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("无法从 JDBC URL 判断方言")));
    }

    @Test
    @DisplayName("问句为空：直接失败，不进入任何通道")
    void blankQuestionFailsFast() {
        AskOutcomeVO outcome = router.ask(AskRequestVO.builder()
                .question("  ").model(model()).datasource(datasource()).tenantId(100L).build());

        assertEquals(AskStatusEnumVO.FAILED, outcome.getStatus());
        assertEquals(0, planService.calls);
        assertEquals(0, freeformService.calls);
    }

    // ── 构造辅助 ──────────────────────────────────────────────────────────

    private AskRequestVO request() {
        return AskRequestVO.builder()
                .question(QUESTION)
                .model(model())
                .datasource(datasource())
                .tenantId(100L)
                .build();
    }

    /** 用户点了「改用模型直接写 SQL」的那两个开关 */
    private AskRequestVO request(boolean forceFreeform, boolean planOnly) {
        return AskRequestVO.builder()
                .question(QUESTION)
                .model(model())
                .datasource(datasource())
                .tenantId(100L)
                .forceFreeform(forceFreeform)
                .planOnly(planOnly)
                .build();
    }

    // ── 强制走通道 B（确认卡上的「改用模型直接写 SQL」） ─────────────────

    @Test
    @DisplayName("强制走 B 的预览：不跑通道 A、不执行 SQL，只签 planId")
    void forceFreeformPreviewSignsPlanWithoutExecuting() {
        freeformService.outcome = freeformSql("select 1", List.of("按地区分组"));

        AskOutcomeVO outcome = router.ask(request(true, true));

        assertEquals(AskStatusEnumVO.PREVIEW, outcome.getStatus());
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel(), "卡面必须标成模型直写");
        assertNotNull(outcome.getPlanId(), "没有 planId 就没有「确认并查询」可点");
        assertEquals(0, planService.calls, "用户已否决 A，再跑一遍是白烧模型调用");
        assertEquals(1, recallService.calls, "A 不跑，召回必须自己取，否则 B 没有表范围");
        assertEquals(0, executePort.calls, "预览只出计划，绝不执行");
        assertEquals(0, compileService.calls(), "B 的 SQL 不经编译");
        assertEquals(List.of("按地区分组"), outcome.getAssumptions(), "假设要带到卡上给人核");
    }

    @Test
    @DisplayName("强制走 B 且不预览：直接执行模型写的 SQL，通道标成 freeform")
    void forceFreeformExecutesWhenNotPlanOnly() {
        freeformService.outcome = freeformSql("select sum(total_amount) from sd_sales_order",
                usage(50, 10, 0));
        executePort.enqueue(rows("42"));

        AskOutcomeVO outcome = router.ask(request(true, false));

        assertEquals(AskStatusEnumVO.ANSWERED, outcome.getStatus());
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        assertEquals(0, planService.calls);
        assertEquals(1, executePort.calls);
    }

    @Test
    @DisplayName("强制走 B 时模型拒答：如实拒答（可改问法），不报成系统失败")
    void forcedFreeformRefusalIsRefusedNotFailed() {
        freeformService.outcome = FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.REFUSE)
                .refuseReason("语义层里没有区域这一列")
                .build();

        AskOutcomeVO outcome = router.ask(request(true, true));

        assertEquals(AskStatusEnumVO.REFUSED, outcome.getStatus());
        assertEquals("语义层里没有区域这一列", outcome.getUnsupported());
    }

    @Test
    @DisplayName("改假设：不跑通道 A，新口径拼进问句并作为已确认前提送进模型")
    void revisedAssumptionRewritesQuestionWithoutChannelA() {
        freeformService.outcome = freeformSql("select 1", List.of());

        AskOutcomeVO outcome = router.ask(AskRequestVO.builder()
                .question("各区域的销售额分别是多少")
                .model(model())
                .datasource(datasource())
                .tenantId(100L)
                .planOnly(true)
                .assumptionEdits(List.of(AssumptionPatchVO.builder()
                        .assumption("仅统计订单状态 2~5")
                        .value("只统计已完成的订单")
                        .build()))
                .build());

        assertEquals(AskStatusEnumVO.PREVIEW, outcome.getStatus());
        assertEquals(AskChannelEnumVO.FREEFORM, outcome.getChannel());
        assertEquals(0, planService.calls, "改假设不该重跑通道 A：那版理解已经不对了");
        assertNotNull(outcome.getPlanId(), "改完要回一张可确认的新卡");
        assertEquals("各区域的销售额分别是多少（补充：模型的假设「仅统计订单状态 2~5」=只统计已完成的订单）",
                outcome.getQuestion(), "拼好的那句是口径的唯一载体（卡面 + query_log）");
        assertEquals(List.of("模型的假设「仅统计订单状态 2~5」=只统计已完成的订单"),
                freeformService.lastRequest.getConfirmed(), "新口径必须以已确认前提进提示词");
        assertEquals(0, freeformService.lastRequest.getClarifyRound(),
                "这不是模型问出来的那一轮，算进澄清轮次会弄脏占比");
        assertEquals("各区域的销售额分别是多少", recallService.lastQuestion,
                "召回只能吃原问句：拼好的「（补充：…）」会让命中退化成只有表清单，B 直接跳过");
        assertEquals("各区域的销售额分别是多少", freeformService.lastRequest.getQuestion(),
                "提示词同样用原问句，改写的口径走 confirmed");
        assertEquals(List.of("模型的假设「仅统计订单状态 2~5」=只统计已完成的订单"),
                outcome.getConfirmed(),
                "卡面「已确认口径」区块读这一项：不带出去，用户就看不出哪条口径是自己定的");
    }

    @Test
    @DisplayName("卡面回填后再改一次：剥掉旧「（补充：…）」重新拼，不叠加、召回仍吃原问句")
    void secondRevisionDoesNotStackSupplements() {
        freeformService.outcome = freeformSql("select 1", List.of());

        AskOutcomeVO outcome = router.ask(AskRequestVO.builder()
                .question("各区域的销售额分别是多少（补充：模型的假设「老口径」=按省份）")
                .model(model())
                .datasource(datasource())
                .tenantId(100L)
                .planOnly(true)
                .assumptionEdits(List.of(AssumptionPatchVO.builder()
                        .assumption("新口径")
                        .value("按城市")
                        .build()))
                .build());

        assertEquals("各区域的销售额分别是多少（补充：模型的假设「老口径」=按省份；"
                        + "模型的假设「新口径」=按城市）",
                outcome.getQuestion(), "旧口径保留、新口径并列，不能出现两个「（补充：」");
        assertEquals("各区域的销售额分别是多少", recallService.lastQuestion,
                "回填的是拼好的整句，召回必须用剥出来的原问句");
        assertEquals(2, freeformService.lastRequest.getConfirmed().size(),
                "两条口径都要作为已确认前提进提示词");
    }

    @Test
    @DisplayName("假设被撤销（新口径为空）：不把空前提送进模型，按原问句重写")
    void blankAssumptionEditIsNotSentToModel() {
        freeformService.outcome = freeformSql("select 1", List.of());

        AskOutcomeVO outcome = router.ask(AskRequestVO.builder()
                .question("各区域的销售额分别是多少")
                .model(model())
                .datasource(datasource())
                .tenantId(100L)
                .planOnly(true)
                .assumptionEdits(List.of(AssumptionPatchVO.builder()
                        .assumption("仅统计订单状态 2~5")
                        .value("   ")
                        .build()))
                .build());

        assertEquals("各区域的销售额分别是多少", outcome.getQuestion(),
                "没有有效修改就不该拼出「（补充：）」");
        assertTrue(freeformService.lastRequest.getConfirmed().isEmpty(),
                "空口径不能当已确认前提：模型会照着空字符串把这条前提删掉");
    }

    private SemanticModelAggregate model() {
        MetaTableEntity table = MetaTableEntity.builder()
                .name("sd_sales_order").bizName("销售订单").grain("一张订单").queryable(true).build();
        MetaMetricEntity metric = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(sd_sales_order.total_amount)")
                .requires(List.of("sd_sales_order"))
                .caliber(MetricCaliberVO.of("含税金额", null))
                .build();
        return new SemanticModelAggregate("t100_erp", List.of(table), List.of(), List.of(metric));
    }

    private DatasourceEntity datasource() {
        return datasource("jdbc:mysql://localhost:13306/erp_mfg");
    }

    private DatasourceEntity datasource(String jdbcUrl) {
        return DatasourceEntity.builder()
                .id(3L).code("erp").name("ERP")
                .jdbcUrl(jdbcUrl).username("nl2sql_ddd_ro").passwordEnc("v1:x:y")
                .dbProduct("MySQL").status(DatasourceStatusEnumVO.ACTIVE).tenantId(100L)
                .build();
    }

    private RecallResultVO recall() {
        return new RecallResultVO(List.of("sd_sales_order"), List.of(), true, "dashscope", false,
                false, true, List.of());
    }

    private IrPlanVO planWithIr(RecallResultVO recall) {
        return IrPlanVO.builder()
                .ir(new QueryIRVO())
                .recall(recall)
                .notes(List.of("首轮校验通过"))
                .build();
    }

    private IrPlanVO planRefused(String reason) {
        return IrPlanVO.builder()
                .recall(recall())
                .refused(true)
                .unsupported(reason)
                .notes(List.of("模型拒答"))
                .build();
    }

    private IrPlanVO planNotExecutable() {
        return IrPlanVO.builder()
                .recall(recall())
                .notes(List.of("自愈 2 轮后仍不可执行"))
                .build();
    }

    private LlmUsageVO usage(int prompt, int completion, int cached) {
        return LlmUsageVO.builder()
                .modelMode("openai-compatible:fake")
                .origin(LlmOriginEnumVO.REAL)
                .promptTokens(prompt)
                .completionTokens(completion)
                .cachedTokens(cached)
                .build();
    }

    private FreeformOutcomeVO freeformSql(String sql, LlmUsageVO usage) {
        return FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.SQL)
                .sql(sql)
                .labels(Map.of("amount", "销售额"))
                .rounds(1)
                .usage(usage)
                .build();
    }

    private FreeformOutcomeVO freeformSql(String sql, List<String> assumptions) {
        return FreeformOutcomeVO.builder()
                .status(FreeformStatusEnumVO.SQL)
                .sql(sql)
                .assumptions(assumptions)
                .labels(Map.of("amount", "销售额"))
                .dimensions(List.of())
                .reasoning("按订单头金额求和")
                .rounds(1)
                .build();
    }

    private QueryResultVO rows(String value) {
        return new QueryResultVO(List.of("amount"), List.of(List.of(value)), false, 3L, List.of());
    }

    private QueryResultVO empty() {
        return new QueryResultVO(List.of("amount"), List.of(), false, 2L, List.of());
    }

    // ── 假实现 ────────────────────────────────────────────────────────────

    private static final class FakePlanService implements IIrPlanService {

        private IrPlanVO response;

        private int calls;

        private int invalidateCalls;

        @Override
        public IrPlanVO plan(String question, SemanticModelAggregate model, Long tenantId) {
            calls++;
            return response;
        }

        @Override
        public void invalidate(IrPlanVO plan) {
            invalidateCalls++;
        }
    }

    private static final class FakeCompileService implements ISqlCompileService {

        private boolean compileFails;

        private int calls;

        int calls() {
            return calls;
        }

        @Override
        public CompiledSqlVO compile(QueryIRVO ir, SemanticModelAggregate model,
                                     SqlDialectEnumVO dialect) {
            calls++;
            if (compileFails) {
                throw new IllegalStateException("表之间缺少关联路径");
            }
            return new CompiledSqlVO("select sum(total_amount) from sd_sales_order", Map.of(),
                    List.of("amount"));
        }
    }

    /** 召回桩。 */
    private static final class FakeRecallService
            implements vip.changpeng.nl2sql.domain.retrieval.service.IRecallService {

        private int calls;

        /** 召回实际拿到的那句话：用来断言"拼好的口径句不能进召回" */
        private String lastQuestion;

        @Override
        public RecallResultVO recall(String question, SemanticModelAggregate model) {
            calls++;
            lastQuestion = question;
            return new RecallResultVO(List.of("sd_sales_order"), List.of(), true, "dashscope",
                    false, false, true, List.of());
        }
    }

    private static final class FakeExecutePort implements IQueryExecutePort {

        private final Deque<Object> queue = new ArrayDeque<>();

        private int calls;

        void enqueue(Object value) {
            queue.add(value);
        }

        @Override
        public QueryResultVO execute(DatasourceEntity datasource, String sql,
                                     Map<String, Object> params, QueryOptionsVO options) {
            calls++;
            Object next = queue.poll();
            if (next instanceof RuntimeException error) {
                throw error;
            }
            return next == null ? QueryResultVO.empty() : (QueryResultVO) next;
        }
    }

    /** 计划暂存桩：内存实现，够本测试的 preview 分支用。 */
    private static final class FakePlanStore implements IPlanStorePort {

        private final java.util.Map<String, StoredPlan> plans = new java.util.LinkedHashMap<>();

        private int seq;

        @Override
        public String save(StoredPlan plan) {
            String id = "fake-plan-" + (++seq);
            plans.put(id, plan);
            return id;
        }

        @Override
        public java.util.Optional<StoredPlan> load(String planId, Long actingTenantId) {
            StoredPlan plan = plans.get(planId);
            if (plan == null) {
                return java.util.Optional.empty();
            }
            if (plan.getTenantId() != null && actingTenantId != null
                    && !plan.getTenantId().equals(actingTenantId)) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(plan);
        }
    }

    private static final class FakeMaskService implements IResultMaskService {

        @Override
        public QueryResultVO mask(QueryResultVO result, SemanticModelAggregate model) {
            return new QueryResultVO(result.getColumns(), result.getRows(), result.isTruncated(),
                    result.getElapsedMillis(), List.of("amount"));
        }
    }

    private static final class FakeFreeformService implements IFreeformService {

        private FreeformOutcomeVO outcome;

        private FreeformRequestVO lastRequest;

        private int calls;

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public FreeformOutcomeVO propose(FreeformRequestVO request, SemanticModelAggregate model) {
            calls++;
            lastRequest = request;
            return outcome;
        }
    }
}
