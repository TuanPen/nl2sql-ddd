package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.model.valobj.SelfHealResultVO;
import vip.changpeng.nl2sql.domain.ask.service.impl.IrSelfHealServiceImpl;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRoleEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.HealPromptStrategy;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrIssueVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.infrastructure.adapter.port.JacksonIrParsePort;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 自愈测试。 */
class SelfHealServiceTest {

    // 桩

    /** 按脚本逐次返回预设输出，并记录被调用了多少次 */
    private static class ScriptedLlm implements ILlmPort {

        private static final int PROMPT_TOKENS = 100;

        private static final int COMPLETION_TOKENS = 20;

        private static final int CACHED_TOKENS = 60;

        private final Deque<LlmResponseVO> replies = new ArrayDeque<>();

        private final List<LlmRequestVO> requests = new ArrayList<>();

        private boolean real = true;

        ScriptedLlm reply(String content) {
            // 带上固定的 token 数：不写的话断言"自愈花了多少 token"只能恒等于 0， 而这条断言恰恰是自愈与观测要的（自愈是整条链路里最贵的一段）
            replies.add(LlmResponseVO.builder().content(content).model("fake")
                    .promptTokens(PROMPT_TOKENS).completionTokens(COMPLETION_TOKENS)
                    .cachedTokens(CACHED_TOKENS).build());
            return this;
        }

        ScriptedLlm replyTruncated() {
            replies.add(LlmResponseVO.builder().content("{\"metric\":").model("fake")
                    .truncated(true).build());
            return this;
        }

        ScriptedLlm offline() {
            this.real = false;
            return this;
        }

        @Override
        public LlmResponseVO complete(LlmRequestVO request) {
            requests.add(request);
            return replies.isEmpty()
                    ? LlmResponseVO.builder().content("{}").model("fake").build()
                    : replies.poll();
        }

        @Override
        public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
            LlmResponseVO response = complete(request);
            onChunk.accept(response.getContent());
            return response;
        }

        @Override
        public String mode() {
            return real ? "openai-compatible:fake" : "offline";
        }

        @Override
        public boolean realModel() {
            return real;
        }
    }

    /** 只认 order_amount 的校验桩：别的指标一律判阻断，用来模拟"第一轮选错指标" */
    private static class MetricOnlyValidator implements IIrValidateService {

        @Override
        public IrValidateResultVO validate(QueryIRVO raw, SemanticModelAggregate model, String question) {
            if (raw == null || raw.getMetrics() == null || raw.getMetrics().isEmpty()) {
                return new IrValidateResultVO(raw, List.of(),
                        List.of(IrIssueVO.error("metric", "没有可用的指标", "指标必须是语义层里的 code")));
            }
            String code = raw.getMetrics().get(0).getCode();
            if ("order_amount".equals(code)) {
                return new IrValidateResultVO(raw, List.of("校验通过"), List.of());
            }
            return new IrValidateResultVO(raw, List.of(),
                    List.of(IrIssueVO.error("metric",
                            "指标「" + code + "」不在语义层里", "可用指标: order_amount")));
        }
    }

    // 模型与召回

    private SemanticModelAggregate model() {
        MetaTableEntity order = MetaTableEntity.builder()
                .name("t_order").bizName("订单").queryable(true).sensitive(false)
                .columns(List.of(
                        MetaColumnEntity.builder().tableName("t_order").name("amount").bizName("金额")
                                .dataType("numeric").role(ColumnRoleEnumVO.MEASURE)
                                .queryable(true).sensitive(false).build(),
                        MetaColumnEntity.builder().tableName("t_order").name("created_at").bizName("下单时间")
                                .dataType("timestamp").role(ColumnRoleEnumVO.TIME)
                                .queryable(true).sensitive(false).build()))
                .build();
        MetaMetricEntity metric = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order")).defaultTimeCol("t_order.created_at").build();
        return new SemanticModelAggregate("erp", List.of(order), List.of(), List.of(metric));
    }

    private RecallResultVO recall() {
        return new RecallResultVO(List.of("t_order"),
                List.of(RecallHitVO.builder().refKey("order_amount").chunkType(ChunkTypeEnumVO.METRIC)
                        .score(1.0).matchedBy("keyword").build()),
                true, "hash", false, false, true, List.of());
    }

    private IrSelfHealServiceImpl service(ILlmPort llm) {
        IrPromptStrategy ir = new IrPromptStrategy(PromptLayoutEnumVO.LEGACY);
        return new IrSelfHealServiceImpl(llm,
                new PromptServiceImpl(List.of(ir, new HealPromptStrategy(ir))),
                new JacksonIrParsePort(new ObjectMapper()),
                new MetricOnlyValidator());
    }

    private List<IrIssueVO> wrongMetricIssues() {
        return List.of(IrIssueVO.error("metric", "指标「turnover」不在语义层里", "可用指标: order_amount"));
    }

    // 用例

    @Test
    @DisplayName("第一轮改对就返回可执行结果，并把轮次写进日志")
    void healsInFirstRound() {
        ScriptedLlm llm = new ScriptedLlm().reply("{\"metric\":\"order_amount\",\"limit\":10}");

        SelfHealResultVO heal = service(llm)
                .heal("上个月销售额", recall(), model(), null, "{\"metric\":\"turnover\"}", wrongMetricIssues());
        IrValidateResultVO result = heal.getValidated();

        assertTrue(result.executable(), result.getLogs().toString());
        assertEquals(1, llm.requests.size());
        assertEquals("order_amount", result.getIr().getMetrics().get(0).getCode());
        assertTrue(result.getLogs().stream().anyMatch(log -> log.contains("自愈成功")),
                result.getLogs().toString());
        assertEquals(1, heal.getRounds(), "改对的那一轮也要计入：自愈率的分母是「真的跑过」");
        assertEquals(ScriptedLlm.PROMPT_TOKENS, heal.getUsage().getPromptTokens(),
                "自愈的 token 必须随结果返回，否则一次问答的成本会被算少");
        assertEquals(ScriptedLlm.CACHED_TOKENS, heal.getUsage().getCachedTokens());
    }

    @Test
    @DisplayName("两轮都改不对就停，不能无限重试把延迟越拉越长")
    void stopsAfterMaxRounds() {
        ScriptedLlm llm = new ScriptedLlm()
                .reply("{\"metric\":\"turnover\"}")
                .reply("{\"metric\":\"sales\"}");

        SelfHealResultVO heal = service(llm)
                .heal("上个月销售额", recall(), model(), null, "{\"metric\":\"turnover\"}", wrongMetricIssues());
        IrValidateResultVO result = heal.getValidated();

        assertFalse(result.executable());
        assertEquals(2, llm.requests.size(), "固定的轮数上限必须被遵守");
        assertEquals(2, heal.getRounds());
        assertEquals(ScriptedLlm.PROMPT_TOKENS * 2, heal.getUsage().getPromptTokens(),
                "两轮的 token 要累加：只看最后一轮会把成本算成一半");
        assertTrue(result.getLogs().stream().anyMatch(log -> log.contains("仍不可执行")),
                result.getLogs().toString());
    }

    @Test
    @DisplayName("模型改为拒答就立刻停：再问一轮它还是拒答，只是多花一次调用")
    void stopsWhenModelRefuses() {
        ScriptedLlm llm = new ScriptedLlm().reply("{\"unsupported\":\"没有退款率指标\"}");

        SelfHealResultVO heal = service(llm)
                .heal("退款率是多少", recall(), model(), null, "{\"metric\":\"refund_rate\"}", wrongMetricIssues());
        IrValidateResultVO result = heal.getValidated();

        assertFalse(result.executable());
        assertEquals(1, llm.requests.size());
        assertTrue(result.getLogs().stream().anyMatch(log -> log.contains("改为拒答")),
                result.getLogs().toString());
    }

    @Test
    @DisplayName("输出被截断时不再重试：同一份 prompt 重试同样会截断，只是再烧一次 token")
    void stopsWhenTruncated() {
        ScriptedLlm llm = new ScriptedLlm().replyTruncated();

        SelfHealResultVO heal = service(llm)
                .heal("上个月销售额", recall(), model(), null, "{\"metric\":\"turnover\"}", wrongMetricIssues());
        IrValidateResultVO result = heal.getValidated();

        assertFalse(result.executable());
        assertEquals(1, llm.requests.size());
        assertTrue(result.getLogs().stream().anyMatch(log -> log.contains("截断")),
                result.getLogs().toString());
    }

    @Test
    @DisplayName("离线桩不参与自愈：它只会原样返回 unsupported，重试等于空转")
    void offlineSkipsHeal() {
        ScriptedLlm llm = new ScriptedLlm().offline().reply("{\"metric\":\"order_amount\"}");

        SelfHealResultVO heal = service(llm)
                .heal("上个月销售额", recall(), model(), null, "{}", wrongMetricIssues());
        IrValidateResultVO result = heal.getValidated();

        assertFalse(result.executable());
        assertEquals(0, llm.requests.size(), "离线时一次模型调用都不该发生");
        assertEquals(0, heal.getRounds(), "没尝试过自愈就是 0 轮：进自愈率分母会把成功率稀释");
    }

    @Test
    @DisplayName("没有阻断问题时不做无意义调用")
    void noIssuesNoCall() {
        ScriptedLlm llm = new ScriptedLlm().reply("{\"metric\":\"order_amount\"}");

        SelfHealResultVO heal = service(llm)
                .heal("上个月销售额", recall(), model(), null, "{}", List.of());
        IrValidateResultVO result = heal.getValidated();

        assertEquals(0, llm.requests.size());
        assertFalse(result.executable());
    }

    @Test
    @DisplayName("自愈时系统段与首轮逐字相同：否则提示词缓存前缀失效，成本翻倍")
    void healSystemPromptMatchesFirstRound() {
        IrPromptStrategy ir = new IrPromptStrategy(PromptLayoutEnumVO.LEGACY);
        PromptServiceImpl prompts = new PromptServiceImpl(List.of(ir, new HealPromptStrategy(ir)));

        var first = prompts.build(vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO.builder()
                .scene(vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO.ASK_IR)
                .question("上个月销售额").model(model()).recall(recall()).build());
        var heal = prompts.build(vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO.builder()
                .scene(vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO.HEAL)
                .question("上个月销售额").model(model()).recall(recall())
                .previousError("- [metric] 指标 turnover 不在语义层里")
                .previousOutput("{\"metric\":\"turnover\"}").build());

        assertEquals(first.getSystem(), heal.getSystem(), "自愈必须复用首轮的系统段");
        assertTrue(heal.getUser().contains("指标 turnover 不在语义层里"), "错误要进用户段");
        assertEquals(1, heal.getExtras().size(), "模型上一轮的输出要作为 assistant 消息回放");
        assertEquals(vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRoleEnumVO.ASSISTANT,
                heal.getExtras().get(0).getRole());
    }

    @Test
    @DisplayName("首轮问答进历史：messages 为 [system, 首轮user, 首轮assistant, 本轮user]")
    void healCarriesFirstRoundHistory() {
        IrPromptStrategy ir = new IrPromptStrategy(PromptLayoutEnumVO.LEGACY);
        PromptServiceImpl prompts = new PromptServiceImpl(List.of(ir, new HealPromptStrategy(ir)));
        PromptPairVO firstPair = prompts.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.ASK_IR).question("上个月销售额")
                .model(model()).recall(recall()).today(LocalDate.of(2026, 11, 6)).build());
        String firstOutput = "{\"metric\":\"turnover\"}";

        ScriptedLlm llm = new ScriptedLlm().reply("{\"metric\":\"order_amount\"}");
        new IrSelfHealServiceImpl(llm, prompts, new JacksonIrParsePort(new ObjectMapper()),
                new MetricOnlyValidator())
                .heal("上个月销售额", recall(), model(), firstPair.messages(), firstOutput,
                        wrongMetricIssues());

        List<LlmMessageVO> sent = llm.requests.get(0).getMessages();
        assertEquals(4, sent.size(), "应为 [system, 首轮user, 首轮assistant, 本轮user]");
        assertEquals(firstPair.getSystem(), sent.get(0).getContent(), "系统段必须逐字相同");
        // 这一条是缓存能否命中的分水岭：首轮用户段逐字相同，前缀才能覆盖到 assistant 之前
        assertEquals(firstPair.getUser(), sent.get(1).getContent(), "首轮用户段必须逐字相同");
        assertEquals(LlmRoleEnumVO.ASSISTANT, sent.get(2).getRole());
        assertEquals(firstOutput, sent.get(2).getContent(), "要把模型自己那版放回去让它改");
        assertEquals(LlmRoleEnumVO.USER, sent.get(3).getRole());
        assertTrue(sent.get(3).getContent().contains("不可执行"), "本轮只说哪里错了");
        assertFalse(sent.get(3).getContent().contains("今天是"),
                "问题与日期已在首轮用户段里，重复会让前缀立刻分叉");
    }

    @Test
    @DisplayName("第二轮累积第一轮的问答：前四段与第一轮逐字相同")
    void secondRoundAppendsConversation() {
        IrPromptStrategy ir = new IrPromptStrategy(PromptLayoutEnumVO.LEGACY);
        PromptServiceImpl prompts = new PromptServiceImpl(List.of(ir, new HealPromptStrategy(ir)));
        PromptPairVO firstPair = prompts.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.ASK_IR).question("上个月销售额")
                .model(model()).recall(recall()).today(LocalDate.of(2026, 11, 6)).build());

        ScriptedLlm llm = new ScriptedLlm()
                .reply("{\"metric\":\"turnover\"}")
                .reply("{\"metric\":\"sales\"}");
        new IrSelfHealServiceImpl(llm, prompts, new JacksonIrParsePort(new ObjectMapper()),
                new MetricOnlyValidator())
                .heal("上个月销售额", recall(), model(), firstPair.messages(),
                        "{\"metric\":\"turnover\"}", wrongMetricIssues());

        assertEquals(2, llm.requests.size());
        List<LlmMessageVO> first = llm.requests.get(0).getMessages();
        List<LlmMessageVO> second = llm.requests.get(1).getMessages();
        assertEquals(4, first.size());
        assertEquals(6, second.size(), "第二轮要带上自己上一轮的追问与回答");
        for (int i = 0; i < 4; i++) {
            assertEquals(first.get(i).getContent(), second.get(i).getContent(),
                    "第 " + i + " 段与第一轮必须逐字相同，否则累积历史白做");
        }
        assertEquals(LlmRoleEnumVO.ASSISTANT, second.get(4).getRole());
        assertEquals("{\"metric\":\"turnover\"}", second.get(4).getContent());
    }
}
