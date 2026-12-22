package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.CacheMissReasonEnumVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheHistoryVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.service.IIrPlanService;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 未命中归因的落地验证：规则对不对、库里的值对不对、端点报的数对不对。 */
@SpringBootTest(properties = {
        "nl2sql.embedding.provider=hash",
        "nl2sql.llm.provider=scripted"
})
@AutoConfigureMockMvc
class PlanCacheMissReasonProbeTest {

    private static final String PROBE_DATASET = "zzz_miss_probe";

    private static final String QUESTION = "探针问句：金额合计是多少";

    private static final String TIER_OTHER = "zz-tier-other";

    /** 探针数据集与元数据的租户 必须跟数据源一致 。 */
    private long probeTenant;

    @Autowired
    private MockMvc rawMvc;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISseTicketPort ticketPort;

    /** 打 /api/ask 用（问答面凭证形式与管理台不同，见 AskMockMvc） */
    private AskMockMvc askMvc;

    /** 接入登录鉴权之后 /api/admin/ 需要登录会话。 */
    private AdminMockMvc mockMvc;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort sessionPort;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private IIrPlanService irPlanService;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IPlanCachePort planCachePort;

    @Autowired
    private ILlmPort llmPort;

    @Autowired
    private IPromptService promptService;

    @BeforeEach
    void prepare() throws Exception {
        // 造一个超管会话：既有测试都在写"平台视角"的用例（原先靠不带 X-Acting-Tenant 取得）
        mockMvc = new AdminMockMvc(rawMvc);
        mockMvc.useToken(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort));
        // 这个测试同时打 /api/ask（问答面），用独立包装器带问答面凭证
        askMvc = new AskMockMvc(rawMvc, ticketPort)
                .actAs(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort), 1L, 0L);

        deleteProbeRows();
        Long datasourceId = anyDatasourceId();
        Assumptions.assumeTrue(datasourceId != null, "库里没有可用的数据源，跳过探针");
        probeTenant = datasourceTenant(datasourceId);
        Assumptions.assumeTrue(probeTenant > 0, "数据源没有归属租户，跳过探针");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO dataset (code, name, datasource_id, status, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', '归因探针', " + datasourceId
                    + ", 'active', " + probeTenant + ")");
            statement.executeUpdate("INSERT INTO meta_table (dataset_id, name, biz_name, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', '订单', " + probeTenant + ")");
            statement.executeUpdate("INSERT INTO meta_column"
                    + " (dataset_id, table_name, name, biz_name, data_type, role, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', 'amount', '金额', 'numeric', 'MEASURE', "
                    + probeTenant + ")");
            statement.executeUpdate("INSERT INTO meta_column"
                    + " (dataset_id, table_name, name, biz_name, data_type, role, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', 'created_at', '创建时间', 'timestamp', 'TIME', "
                    + probeTenant + ")");
            statement.executeUpdate("INSERT INTO meta_metric"
                    + " (dataset_id, code, biz_name, expr, requires, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 'probe_amount', '金额合计', 'SUM(amount)',"
                    + " '{t_order}', " + probeTenant + ")");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        deleteProbeRows();
    }

    // 主链路归因

    @Test
    @DisplayName("第一次问：归因为 NO_ENTRY，不是某种失效")
    void firstAskIsNoEntry() {
        IrPlanVO plan = plan();

        assertEquals(CacheMissReasonEnumVO.NO_ENTRY, plan.getCacheMissReason(),
                "没有任何历史行时只能是「从没缓存过」，notes=" + plan.getNotes());
        assertFalse(plan.isCacheHit());
    }

    @Test
    @DisplayName("语义层改过：同档位同格式，只差指纹 → DIGEST_CHANGED")
    void digestChangeIsDetected() {
        PlanCacheKeyVO stale = key(QUESTION, llmPort.mode(), profile(), "stale-" + digest());
        planCachePort.save(stale, validPlan());

        IrPlanVO plan = plan();

        assertEquals(CacheMissReasonEnumVO.DIGEST_CHANGED, plan.getCacheMissReason(),
                "管理台保存语义层的直接后果就是这个，notes=" + plan.getNotes());
    }

    @Test
    @DisplayName("换了档位：报 TIER_CHANGED，而不是把差异赖到语义层上")
    void tierChangeIsDetected() {
        PlanCacheKeyVO otherTier = key(QUESTION, TIER_OTHER, profile(), digest());
        planCachePort.save(otherTier, validPlan());

        IrPlanVO plan = plan();

        assertEquals(CacheMissReasonEnumVO.TIER_CHANGED, plan.getCacheMissReason(),
                "notes=" + plan.getNotes());
    }

    @Test
    @DisplayName("缓存里的计划过不了复验：报 REVALIDATE_FAILED 并就地淘汰")
    void revalidateFailureIsDetected() {
        // 与当前 key 完全一致（含指纹），所以 find 会命中；但引用的指标不存在，复验必失败
        PlanCacheKeyVO alive = key(QUESTION, llmPort.mode(), profile(), digest());
        QueryIRVO broken = new QueryIRVO();
        broken.setMetrics(List.of(new MetricRefVO("metric_that_does_not_exist", null)));
        planCachePort.save(alive, broken);

        IrPlanVO plan = plan();

        assertEquals(CacheMissReasonEnumVO.REVALIDATE_FAILED, plan.getCacheMissReason(),
                "这一档是唯一需要人去查的，不能归成 NO_ENTRY，notes=" + plan.getNotes());
    }

    // 历史与端点

    @Test
    @DisplayName("history 只认同一句：相近但不相同的问句不能被当成历史")
    void historyMatchesExactQuestionOnly() {
        planCachePort.save(key(QUESTION, llmPort.mode(), profile(), "d1"), validPlan());
        planCachePort.save(key(QUESTION, llmPort.mode(), profile(), "d2"), validPlan());
        planCachePort.save(key(QUESTION + "（另一个问法）", llmPort.mode(), profile(), "d3"),
                validPlan());

        List<PlanCacheHistoryVO> history = planCachePort.history(
                key(QUESTION, llmPort.mode(), profile(), digest()));

        assertEquals(2, history.size(),
                "只有同一条问句的两版配置算历史；把相近问句算进来会让每条新问句都被归因成「语义层变更」");
    }

    @Test
    @DisplayName("cache-status：total 是全部、stale 只算指纹对不上的")
    void cacheStatusCountsStaleByDigest() throws Exception {
        planCachePort.save(key(QUESTION, llmPort.mode(), profile(), digest()), validPlan());
        planCachePort.save(key("另一条问句", llmPort.mode(), profile(), "stale-x"), validPlan());

        JsonNode data = cacheStatus(null);

        assertEquals(PROBE_DATASET, data.path("datasetCode").asText());
        assertEquals(2, data.path("total").asInt(), "实际：" + data);
        assertEquals(1, data.path("stale").asInt(), "只有指纹对不上的那条才算作废，实际：" + data);
        assertEquals(1, data.path("staleQuestions").size(), "作废条目要能具体到问句：" + data);
        assertEquals("另一条问句", data.path("staleQuestions").get(0).path("question").asText());
        assertFalse(data.path("semanticDigest").asText().isBlank(), "要回显当前指纹，否则读数无从对比");
    }

    @Test
    @DisplayName("cache-status：别的租户看同一个数据集是 404，不是 403")
    void cacheStatusHidesOtherTenant() throws Exception {
        String body = mockMvc.perform(get("/api/admin/datasets/" + PROBE_DATASET + "/cache-status")
                        .header("X-Acting-Tenant", probeTenant + 1))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertEquals("DATASET", objectMapper.readTree(body).path("stage").asText(),
                "越权必须与不存在同一个 404：403 等于确认这个数据集存在，实际 " + body);
    }

    @Test
    @DisplayName("未命中原因真的落进了 query_log：一次问答一行，且带得上")
    void missReasonLandsInQueryLog() throws Exception {
        String body = askMvc.perform(post("/api/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetCode\":\"" + PROBE_DATASET + "\",\"question\":\""
                                + QUESTION + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode data = objectMapper.readTree(body).path("data");
        long logId = data.path("queryLogId").asLong();
        assertTrue(logId > 0, "没有 queryLogId，归因无从挂载：" + body);

        assertEquals(CacheMissReasonEnumVO.NO_ENTRY.getCode(), missReasonOf(logId),
                "探针数据集此前没有任何缓存条目，实际落库原因见上");
    }

    // 工具

    private IrPlanVO plan() {
        SemanticModelAggregate model = metaRepository.load(PROBE_DATASET, probeTenant);
        assertNotNull(model);
        assertFalse(model.isEmpty(), "探针语义层为空，测不了归因");
        return irPlanService.plan(QUESTION, model, probeTenant);
    }

    private JsonNode cacheStatus(Long actingTenantId) throws Exception {
        var request = get("/api/admin/datasets/" + PROBE_DATASET + "/cache-status");
        if (actingTenantId != null) {
            request = request.header("X-Acting-Tenant", actingTenantId);
        }
        String body = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body).path("data");
    }

    private String missReasonOf(long logId) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT cache_miss_reason FROM query_log WHERE id = " + logId)) {
            assertTrue(rs.next(), "日志行不存在: " + logId);
            return rs.getString(1);
        }
    }

    private String digest() {
        return metaRepository.semanticDigest(PROBE_DATASET, probeTenant);
    }

    private String profile() {
        return promptService.profile(PromptSceneEnumVO.ASK_IR);
    }

    private PlanCacheKeyVO key(String question, String tier, String promptProfile, String semanticDigest) {
        return new PlanCacheKeyVO(PROBE_DATASET, probeTenant, question, tier, promptProfile,
                semanticDigest);
    }

    private QueryIRVO validPlan() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("probe_amount", null)));
        ir.setLimit(10);
        return ir;
    }

    private Long anyDatasourceId() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT id FROM datasource ORDER BY id LIMIT 1")) {
            return rs.next() ? rs.getLong(1) : null;
        }
    }

    private long datasourceTenant(long datasourceId) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tenant_id FROM datasource WHERE id = " + datasourceId)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM query_feedback WHERE query_log_id IN"
                    + " (SELECT id FROM query_log WHERE dataset_id = '" + PROBE_DATASET + "')");
            statement.executeUpdate("DELETE FROM query_log WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM semantic_plan_cache WHERE dataset_code = '"
                    + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM schema_chunk WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_metric WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_column WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_table WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM dataset WHERE code = '" + PROBE_DATASET + "'");
        }
    }
}
