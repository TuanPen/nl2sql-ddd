package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.LlmUsageVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.SelfHealResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IIrSelfHealService;
import vip.changpeng.nl2sql.domain.ask.service.impl.IrPlanServiceImpl;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 计划缓存的行为边界。 */
class IrPlanServiceTest {

    private static final long TENANT = 100L;

    private static final String QUESTION = "今年的销售总额是多少";

    // 假件

    /** 记录调用次数；缓存是否生效全看这个计数 */
    private static final class FakeLlm implements ILlmPort {

        private final List<LlmRequestVO> requests = new ArrayList<>();

        private String mode = "openai-compatible:deepseek-chat";

        private boolean realModel = true;

        private boolean truncated;

        @Override
        public LlmResponseVO complete(LlmRequestVO request) {
            requests.add(request);
            return LlmResponseVO.builder()
                    .content("{\"metrics\":[{\"code\":\"order_amount\"}]}")
                    .model(mode)
                    .truncated(truncated)
                    .build();
        }

        @Override
        public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
            throw new UnsupportedOperationException("本用例不走流式");
        }

        @Override
        public String mode() {
            return mode;
        }

        @Override
        public boolean realModel() {
            return realModel;
        }
    }

    private static final class FakeCache implements IPlanCachePort {

        private final Map<String, QueryIRVO> store = new LinkedHashMap<>();

        private int saves;

        private int evicts;

        private int hits;

        @Override
        public Optional<QueryIRVO> find(PlanCacheKeyVO key) {
            QueryIRVO plan = store.get(key.cacheKey());
            if (plan != null) {
                hits++;
            }
            return Optional.ofNullable(plan);
        }

        @Override
        public void save(PlanCacheKeyVO key, QueryIRVO plan) {
            saves++;
            store.put(key.cacheKey(), plan);
        }

        @Override
        public void evict(PlanCacheKeyVO key) {
            evicts++;
            store.remove(key.cacheKey());
        }

        /** 离线替身一律报"没有历史"。 */
        @Override
        public List<PlanCacheHistoryVO> history(PlanCacheKeyVO key) {
            return List.of();
        }
    }

    private static final class FakeRecall implements IRecallService {

        private boolean confidence = true;

        private int calls;

        @Override
        public RecallResultVO recall(String question, SemanticModelAggregate model) {
            calls++;
            return new RecallResultVO(List.of("sd_sales_order"), List.of(), false, "hash",
                    false, false, confidence, List.of());
        }
    }

    /** 脚本化校验：队列里放 false 表示这一次判阻断，空队列时一律通过 */
    private static final class FakeValidate implements IIrValidateService {

        private final Deque<Boolean> script = new ArrayDeque<>();

        private int calls;

        @Override
        public IrValidateResultVO validate(QueryIRVO raw, SemanticModelAggregate model, String question) {
            calls++;
            Boolean pass = script.poll();
            if (Boolean.FALSE.equals(pass)) {
                return new IrValidateResultVO(null, List.of("校验阻断"),
                        List.of(IrIssueVO.error("dimensions", "字段不存在", "换一个列")));
            }
            return IrValidateResultVO.of(raw);
        }
    }

    private static final class FakeParse implements IIrParsePort {

        private boolean refuse;

        @Override
        public IrParseResultVO parse(String raw) {
            if (refuse) {
                return IrParseResultVO.refused("语义层没有这个指标", raw);
            }
            QueryIRVO ir = new QueryIRVO();
            ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
            return IrParseResultVO.of(ir, raw);
        }
    }

    private static final class FakeHeal implements IIrSelfHealService {

        private int calls;

        /** 模拟"真的调过一轮模型"：轮次要 > 0，否则统计上等于没试过 */
        private int rounds = 1;

        @Override
        public SelfHealResultVO heal(String question, RecallResultVO recall, SemanticModelAggregate model,
                                     List<LlmMessageVO> firstMessages, String rawOutput,
                                     List<IrIssueVO> issues) {
            calls++;
            return SelfHealResultVO.builder()
                    .validated(new IrValidateResultVO(null, List.of("自愈未成功"), issues))
                    .rounds(rounds)
                    .usage(LlmUsageVO.none("openai-compatible:fake", null))
                    .build();
        }
    }

    private static final class FakeMeta implements IMetaRepository {

        private String digest = "digest-1";

        private boolean digestFails;

        @Override
        public SemanticModelAggregate load(String datasetCode, Long tenantId) {
            throw new UnsupportedOperationException("本用例不用 load");
        }

        @Override
        public String semanticDigest(String datasetCode, Long tenantId) {
            if (digestFails) {
                throw new IllegalStateException("连接池已关闭");
            }
            return digest;
        }
    }

    private static final class FakePrompt implements IPromptService {

        @Override
        public PromptPairVO build(PromptContextVO context) {
            return PromptPairVO.builder()
                    .scene(context.getScene())
                    .system("规则段")
                    .user("问题：" + context.questionText())
                    .build();
        }

        @Override
        public boolean supports(PromptSceneEnumVO scene) {
            return true;
        }

        @Override
        public String profile(PromptSceneEnumVO scene) {
            return "legacy";
        }
    }

    // 装配

    private final FakeMeta meta = new FakeMeta();

    private final FakeCache cache = new FakeCache();

    private final FakeRecall recall = new FakeRecall();

    private final FakeLlm llm = new FakeLlm();

    private final FakeParse parse = new FakeParse();

    private final FakeValidate validate = new FakeValidate();

    private final FakeHeal heal = new FakeHeal();

    private IrPlanServiceImpl service() {
        // 数据范围端口：测试里没有业务库，给一个永远"未知"的桩。
        return new IrPlanServiceImpl(meta, cache, recall, new FakePrompt(), llm, parse, validate, heal,
                new EmptyDataRange());
    }

    /** 数据范围桩：一律未知 */
    private static final class EmptyDataRange
            implements vip.changpeng.nl2sql.domain.datasource.adapter.port.IDatasetDataRangePort {

        @Override
        public Range cached(String datasetCode) {
            return Range.unknown();
        }

        @Override
        public Range refresh(String datasetCode, Long tenantId, java.util.List<String> timeColumns) {
            return Range.unknown();
        }
    }

    private SemanticModelAggregate model() {
        MetaTableEntity table = MetaTableEntity.builder()
                .name("sd_sales_order").bizName("销售订单").queryable(true).sensitive(false)
                .columns(List.of(MetaColumnEntity.builder()
                        .tableName("sd_sales_order").name("order_no").bizName("订单号")
                        .dataType("varchar").role(ColumnRoleEnumVO.DIM).queryable(true).sensitive(false)
                        .build()))
                .build();
        return new SemanticModelAggregate("t100_erp", List.of(table), List.of(), List.of());
    }

    // 用例

    @Test
    @DisplayName("首次提问：调模型并写缓存")
    void firstCallGeneratesAndCaches() {
        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertTrue(plan.executable(), plan.getNotes().toString());
        assertFalse(plan.isCacheHit());
        assertEquals(1, llm.requests.size());
        assertEquals(1, cache.saves);
        assertNotNull(plan.getCacheKey());
    }

    @Test
    @DisplayName("同一句话第二次：命中缓存、不再调模型，但仍要复验")
    void secondCallHitsCacheAndSkipsModel() {
        IrPlanServiceImpl service = service();
        service.plan(QUESTION, model(), TENANT);
        IrPlanVO second = service.plan(QUESTION, model(), TENANT);

        assertTrue(second.isCacheHit());
        assertNotNull(second.getCacheKeyVO(), "命中路径也要带完整 key，否则编译失败时淘汰不了");
        assertEquals(1, llm.requests.size(), "命中缓存却还调模型，等于缓存白做了");
        assertEquals(1, recall.calls, "命中缓存时不该再跑召回");
        assertEquals(2, validate.calls, "命中也要复验：语义层可能已经改过了");
    }

    @Test
    @DisplayName("缓存里的计划复验失败：淘汰并重新生成，不让这条问句一直错")
    void staleCachedPlanIsEvictedAndRegenerated() {
        IrPlanServiceImpl service = service();
        service.plan(QUESTION, model(), TENANT);

        // 下一次复验判阻断（模拟语义层改了列名）
        validate.script.add(Boolean.FALSE);
        IrPlanVO second = service.plan(QUESTION, model(), TENANT);

        assertTrue(second.executable(), second.getNotes().toString());
        assertFalse(second.isCacheHit(), "复验失败就不能算命中");
        assertEquals(1, cache.evicts, "失效的计划必须淘汰，否则每次都要先失败一次");
        assertEquals(2, llm.requests.size(), "淘汰后要重新问模型");
        assertTrue(second.getNotes().stream().anyMatch(n -> n.contains("已失效")), second.getNotes().toString());
    }

    @Test
    @DisplayName("编译失败可淘汰：命中过的计划也能按 key 清掉并重新生成")
    void invalidateRemovesCachedPlanAndForcesRegeneration() {
        IrPlanServiceImpl service = service();
        IrPlanVO first = service.plan(QUESTION, model(), TENANT);
        assertNotNull(first.getCacheKeyVO(), "下游淘汰要拿得到完整的 key 对象");
        assertEquals(1, cache.saves);

        service.invalidate(first);

        assertEquals(1, cache.evicts);
        assertTrue(cache.store.isEmpty(), "编译不过的计划不能继续躺在缓存里");
        IrPlanVO second = service.plan(QUESTION, model(), TENANT);
        assertFalse(second.isCacheHit(), "淘汰后必须重新生成，否则同一句话永远失败在同一处");
        assertEquals(2, llm.requests.size());
    }

    @Test
    @DisplayName("没参与缓存的计划：淘汰是空操作，不抛异常")
    void invalidateWithoutKeyIsNoop() {
        meta.digestFails = true;
        IrPlanServiceImpl service = service();
        IrPlanVO plan = service.plan(QUESTION, model(), TENANT);

        service.invalidate(plan);
        service.invalidate(null);

        assertEquals(0, cache.evicts);
    }

    @Test
    @DisplayName("拒答不写缓存：系统变好了却还在拒答，比多花一次调用糟糕得多")
    void refusalIsNotCached() {
        parse.refuse = true;

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertTrue(plan.isRefused());
        assertEquals("语义层没有这个指标", plan.getUnsupported());
        assertEquals(0, cache.saves);
    }

    @Test
    @DisplayName("非真实模型档不写缓存：预置输出不代表模型能力")
    void nonRealModelIsNotCached() {
        llm.mode = "scripted";
        llm.realModel = false;

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertTrue(plan.executable());
        assertEquals(0, cache.saves);
        assertTrue(plan.getNotes().stream().anyMatch(n -> n.contains("不是真实模型")), plan.getNotes().toString());
    }

    @Test
    @DisplayName("低置信召回不写缓存：缓存一个猜测等于让错误对所有人生效")
    void lowConfidenceRecallIsNotCached() {
        recall.confidence = false;

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertTrue(plan.executable());
        assertEquals(0, cache.saves);
        assertTrue(plan.getNotes().stream().anyMatch(n -> n.contains("置信度不足")), plan.getNotes().toString());
    }

    @Test
    @DisplayName("语义指纹读不到：整条缓存跳过，而不是拿固定指纹凑合")
    void digestFailureSkipsCacheEntirely() {
        meta.digestFails = true;

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertTrue(plan.executable(), "缓存是旁路，读不到指纹不该让问答失败");
        assertNull(plan.getCacheKey());
        assertEquals(0, cache.saves);
        assertEquals(0, cache.hits);
    }

    @Test
    @DisplayName("语义层变了 key 就变：同一句话不会命中旧口径的计划")
    void semanticChangeProducesDifferentKey() {
        IrPlanServiceImpl service = service();
        service.plan(QUESTION, model(), TENANT);

        meta.digest = "digest-2";
        IrPlanVO afterChange = service.plan(QUESTION, model(), TENANT);

        assertFalse(afterChange.isCacheHit(), "语义层改了还命中旧计划，等于改了没生效");
        assertEquals(2, llm.requests.size());
    }

    @Test
    @DisplayName("输出被截断：如实报告，不再浪费一次解析与自愈")
    void truncatedResponseIsReported() {
        llm.truncated = true;

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertFalse(plan.executable());
        assertEquals(0, cache.saves);
        assertTrue(plan.getNotes().stream().anyMatch(n -> n.contains("截断")), plan.getNotes().toString());
    }

    @Test
    @DisplayName("自愈也没救回来：不写缓存，并保留自愈后的阻断问题")
    void blockingAfterHealIsNotCached() {
        validate.script.add(Boolean.FALSE);

        IrPlanVO plan = service().plan(QUESTION, model(), TENANT);

        assertFalse(plan.executable());
        assertTrue(plan.isHealed(), "走过自愈就要标出来，否则统计自愈成功率时会漏掉失败的一半");
        assertEquals(1, heal.calls);
        assertEquals(0, cache.saves);
        assertFalse(plan.getIssues().isEmpty(), "要把阻断问题带出去，上层才能解释为什么答不了");
    }

    @Test
    @DisplayName("空语义层直接失败：不为一句注定失败的话去烧模型调用")
    void emptyModelDoesNotCallModel() {
        SemanticModelAggregate empty = new SemanticModelAggregate("t100_erp", List.of(), List.of(), List.of());

        IrPlanVO plan = service().plan(QUESTION, empty, TENANT);

        assertFalse(plan.executable());
        assertEquals(0, llm.requests.size());
    }
}
