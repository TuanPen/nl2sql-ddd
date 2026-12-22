package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IFreeformParsePort;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformPolicyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformStatusEnumVO;
import vip.changpeng.nl2sql.domain.ask.service.impl.FreeformServiceImpl;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.FreeformPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlGuardPolicyVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlGuardService;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.SqlDialectFactory;
import vip.changpeng.nl2sql.infrastructure.adapter.port.JacksonFreeformParsePort;
import vip.changpeng.nl2sql.types.exception.AppException;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 通道 B 的编排（通道 B）。 */
class FreeformServiceTest {

    private static final String SQL_OK = "{\"reasoning\":\"按订单计数\","
            + "\"sql\":\"select count(*) as c from t_order\","
            + "\"assumptions\":[\"按全部订单算\"],\"labels\":{\"c\":\"订单数\"},\"dimensions\":[]}";

    private static final String SQL_BAD = "{\"reasoning\":\"猜一列\","
            + "\"sql\":\"select bad_col from t_order\"}";

    @Test
    @DisplayName("通道 B 不得依赖计划缓存：key 里没有『通道』这一维，误接会与 A 互相覆盖")
    void freeformServiceHasNoPlanCacheDependency() {
        for (Field field : FreeformServiceImpl.class.getDeclaredFields()) {
            assertFalse(IPlanCachePort.class.isAssignableFrom(field.getType()),
                    "FreeformServiceImpl 注入了 " + field.getName()
                            + "：通道 B 不进计划缓存，理由见 IFreeformService。"
                            + "加『通道』维度不是解法——那会把误接变成一次合法调用");
            assertFalse(field.getName().toLowerCase().contains("cache"),
                    "FreeformServiceImpl 出现缓存相关字段: " + field.getName());
        }
        for (Constructor<?> constructor : FreeformServiceImpl.class.getConstructors()) {
            for (Class<?> type : constructor.getParameterTypes()) {
                assertFalse(IPlanCachePort.class.isAssignableFrom(type),
                        "通道 B 的构造参数里出现了计划缓存端口");
            }
        }
    }

    @Test
    @DisplayName("模型给出 SQL 就过网关并返回，assumptions/labels 一并带出")
    void producesGuardCheckedSql() {
        RecordingGuard guard = new RecordingGuard();
        QueueLlm llm = new QueueLlm(SQL_OK);
        FreeformServiceImpl service = service(llm, guard, FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertEquals(FreeformStatusEnumVO.SQL, outcome.getStatus(), outcome.getNotes().toString());
        assertTrue(outcome.executable());
        assertTrue(outcome.getSql().contains("count(*)"));
        assertEquals(1, outcome.getAssumptions().size(), "假设要带出去，用户才能判断这个数能不能用");
        assertEquals("订单数", outcome.getLabels().get("c"));
        assertEquals(1, guard.calls, "B 的 SQL 必须过安全网关，不能直接执行");
        assertEquals(1, llm.requests.size());
    }

    @Test
    @DisplayName("网关拒绝后回灌原话重试：只说『不允许』模型改不动")
    void guardRejectionIsFedBackToModel() {
        RecordingGuard guard = new RecordingGuard();
        QueueLlm llm = new QueueLlm(SQL_BAD, SQL_OK);
        FreeformServiceImpl service = service(llm, guard, FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertEquals(FreeformStatusEnumVO.SQL, outcome.getStatus(), outcome.getNotes().toString());
        assertEquals(2, llm.requests.size(), "被网关拒绝应当再试一轮");
        String secondUser = lastMessage(llm.requests.get(1));
        assertTrue(secondUser.contains("bad_col"), "要把网关的原话回灌，模型才知道改哪一列");
        assertTrue(secondUser.contains("已登记"), "hint 也要带上，否则模型只知道错、不知道怎么改");
    }

    @Test
    @DisplayName("澄清问题最多 2 个：七八个问题的卡片没人会填")
    void clarifyQuestionsAreTruncated() {
        String clarify = "{\"reasoning\":\"口径不明\",\"clarify\":["
                + "{\"id\":\"q1\",\"question\":\"算金额还是数量\",\"options\":[\"金额\",\"数量\"]},"
                + "{\"id\":\"q2\",\"question\":\"按订单还是按明细\"},"
                + "{\"id\":\"q3\",\"question\":\"含税还是不含税\"}]}";
        FreeformServiceImpl service = service(new QueueLlm(clarify), new RecordingGuard(),
                FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertEquals(FreeformStatusEnumVO.CLARIFY, outcome.getStatus());
        assertEquals(2, outcome.getClarify().size(), "解析层要夹住数量上限");
        assertEquals(1, outcome.getClarifyRound(), "调用方据此累加轮次");
    }

    @Test
    @DisplayName("澄清轮次用完仍想反问：当成格式不对再给一次机会，不返回没有出口的卡")
    void clarifyIsForbiddenOnLastRound() {
        String clarify = "{\"clarify\":[{\"id\":\"q1\",\"question\":\"算哪个口径\"}]}";
        QueueLlm llm = new QueueLlm(clarify, SQL_OK);
        FreeformServiceImpl service = service(llm, new RecordingGuard(), FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(
                request().clarifyRound(2).build(), model());

        assertEquals(FreeformStatusEnumVO.SQL, outcome.getStatus(), outcome.getNotes().toString());
        assertTrue(lastMessage(llm.requests.get(1)).contains("澄清轮次已用完"));
    }

    @Test
    @DisplayName("一次性接口不许澄清：口径由模型自己定，但必须写进 assumptions")
    void noUserModeForbidsClarify() {
        String clarify = "{\"clarify\":[{\"id\":\"q1\",\"question\":\"算哪个口径\"}]}";
        QueueLlm llm = new QueueLlm(clarify, SQL_OK);
        FreeformServiceImpl service = service(llm, new RecordingGuard(), FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(
                request().userAvailable(false).build(), model());

        assertEquals(FreeformStatusEnumVO.SQL, outcome.getStatus(), outcome.getNotes().toString());
        String secondUser = lastMessage(llm.requests.get(1));
        assertTrue(secondUser.contains("没有用户可问"), "不能对它说『轮次已用完』——那会让它以为用户放弃回答");
    }

    @Test
    @DisplayName("模型拒答不重试：再问一轮还是拒答，只是多花一次调用")
    void refusalIsNotRetried() {
        QueueLlm llm = new QueueLlm("{\"refuse\":\"表里没有退款字段\"}");
        FreeformServiceImpl service = service(llm, new RecordingGuard(), FreeformPolicyVO.defaults());

        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertEquals(FreeformStatusEnumVO.REFUSE, outcome.getStatus());
        assertEquals("表里没有退款字段", outcome.getRefuseReason());
        assertEquals(1, llm.requests.size());
    }

    @Test
    @DisplayName("非真实模型一律不走 B：桩写出的 SQL 能执行，但结果是错的")
    void offlineModelIsNotAvailable() {
        QueueLlm llm = new QueueLlm(SQL_OK);
        llm.mode = "offline:stub";
        FreeformServiceImpl service = service(llm, new RecordingGuard(), FreeformPolicyVO.defaults());

        assertFalse(service.available());
        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertTrue(outcome.skipped());
        assertEquals(0, llm.requests.size());
    }

    @Test
    @DisplayName("召回为空/范围过宽时不走 B：只有表名会让模型去猜列名")
    void unusableRecallSkipsFreeform() {
        FreeformServiceImpl service = service(new QueueLlm(SQL_OK), new RecordingGuard(),
                FreeformPolicyVO.defaults());

        FreeformOutcomeVO empty = service.propose(
                request().recall(emptyRecall(false)).build(), model());
        assertTrue(empty.skipped());

        FreeformOutcomeVO wide = service.propose(
                request().recall(emptyRecall(true)).build(), model());
        assertTrue(wide.skipped());
        assertTrue(wide.getNotes().stream().anyMatch(note -> note.contains("范围过宽")));
    }

    @Test
    @DisplayName("列数超上限不走 B：在几百列里挑，挑错的代价和猜一样")
    void tooManyColumnsSkipsFreeform() {
        FreeformServiceImpl service = service(new QueueLlm(SQL_OK), new RecordingGuard(),
                FreeformPolicyVO.builder().maxColumns(1).build());

        FreeformOutcomeVO outcome = service.propose(request().build(), model());

        assertTrue(outcome.skipped());
        assertTrue(outcome.getNotes().stream().anyMatch(note -> note.contains("超过上限")));
    }

    @Test
    @DisplayName("策略装配用的是 FREEFORM_SQL，不是回落到 ASK_IR")
    void usesFreeformScene() {
        PromptServiceImpl prompts = prompts();
        assertTrue(prompts.supports(PromptSceneEnumVO.FREEFORM_SQL));
        String system = prompts.build(vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO.builder()
                .scene(PromptSceneEnumVO.FREEFORM_SQL).question("q").model(model())
                .recall(recall()).build()).getSystem();
        assertTrue(system.contains("写一条 SQL"));
        assertFalse(system.contains("你没有写 SQL 的权限"));
    }

    // 装配

    private FreeformServiceImpl service(ILlmPort llm, ISqlGuardService guard, FreeformPolicyVO policy) {
        IFreeformParsePort parsePort = new JacksonFreeformParsePort(new ObjectMapper());
        return new FreeformServiceImpl(llm, prompts(), parsePort, guard, policy);
    }

    private PromptServiceImpl prompts() {
        return new PromptServiceImpl(List.of(new FreeformPromptStrategy(new SqlDialectFactory())));
    }

    private FreeformRequestVO.FreeformRequestVOBuilder request() {
        return FreeformRequestVO.builder()
                .question("每张订单平均有几个客户")
                .recall(recall())
                .dialect(SqlDialectEnumVO.MYSQL)
                .dbProduct("MySQL 8.0");
    }

    private String lastMessage(LlmRequestVO request) {
        List<LlmMessageVO> messages = request.getMessages();
        return messages.get(messages.size() - 1).getContent();
    }

    private MetaColumnEntity column(String table, String name, ColumnRoleEnumVO role, String type) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(name).dataType(type).role(role)
                .queryable(true).sensitive(false).build();
    }

    private SemanticModelAggregate model() {
        MetaTableEntity order = MetaTableEntity.builder()
                .name("t_order").bizName("销售订单").grain("一张订单")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "id", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_order", "customer_id", ColumnRoleEnumVO.FK, "bigint"),
                        column("t_order", "amount", ColumnRoleEnumVO.MEASURE, "MONEY")))
                .build();
        MetaMetricEntity metric = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order")).build();
        return new SemanticModelAggregate("erp", List.of(order), List.of(), List.of(metric));
    }

    private RecallResultVO recall() {
        List<RecallHitVO> hits = new ArrayList<>();
        hits.add(RecallHitVO.builder().refKey("t_order").chunkType(ChunkTypeEnumVO.TABLE)
                .score(1.0).matchedBy("keyword").build());
        return new RecallResultVO(List.of("t_order"), hits, true, "hash", false, false, true, List.of());
    }

    /** 两种"召回不能用"的形态。 */
    private RecallResultVO emptyRecall(boolean wide) {
        if (!wide) {
            return new RecallResultVO(List.of(), List.of(), true, "hash", true, false, false, List.of());
        }
        return new RecallResultVO(List.of("t_order"), List.of(), true, "hash", false, true, false, List.of());
    }

    // 替身

    /** 按队列返回预置输出，并记录每次请求 */
    private static final class QueueLlm implements ILlmPort {

        private final Deque<String> replies = new ArrayDeque<>();

        private final List<LlmRequestVO> requests = new ArrayList<>();

        private String mode = "fake:real";

        private QueueLlm(String... replies) {
            this.replies.addAll(List.of(replies));
        }

        @Override
        public LlmResponseVO complete(LlmRequestVO request) {
            requests.add(request);
            String content = replies.isEmpty() ? "" : replies.poll();
            return LlmResponseVO.builder().content(content).model(mode).elapsedMillis(1L).build();
        }

        @Override
        public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
            return complete(request);
        }

        @Override
        public String mode() {
            return mode;
        }
    }

    /** 只拒一种列，用于验证"回灌原话"这条路径 */
    private static final class RecordingGuard implements ISqlGuardService {

        private int calls;

        @Override
        public String check(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect,
                            SqlGuardPolicyVO policy) {
            throw new UnsupportedOperationException("通道 A 的网关不应在 B 的测试里被调用");
        }

        @Override
        public String checkFreeform(String sql, SemanticModelAggregate model, SqlDialectEnumVO dialect,
                                    SqlGuardPolicyVO policy) {
            calls++;
            if (sql != null && sql.contains("bad_col")) {
                throw new AppException("403", "拒绝执行：列 bad_col 不在授权清单内",
                        "只能使用元数据里已登记、且可查询的列");
            }
            return sql;
        }
    }
}
