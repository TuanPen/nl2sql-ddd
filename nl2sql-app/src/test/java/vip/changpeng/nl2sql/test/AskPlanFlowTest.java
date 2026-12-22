package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanStorePort;
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;

import javax.sql.DataSource;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 问答主流程问答主流程：preview → execute → stream/confirmed。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class AskPlanFlowTest {

    private static final String DATASET = "t100_erp";

    private static final long OWNER = 100L;

    private static final String QUESTION = "一共有多少张销售订单";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ISessionPort sessionPort;

    @Autowired
    private IPlanStorePort planStore;

    @Autowired
    private DataSource dataSource;

    private String token;

    @BeforeEach
    void login() {
        token = AdminSessions.tenantUserAllPerms(sessionPort, OWNER);
    }

    @AfterEach
    void cleanup() {
        sessionPort.remove(token);
    }

    // preview

    @Test
    void previewReturnsPlanWithoutExecuting() throws Exception {
        long before = queryLogCount();

        MvcResult r = preview(QUESTION);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        JsonNode data = json(r).path("data");
        assertEquals("preview", data.path("status").asText(),
                "预览是一个独立状态：不能复用 answered（会被当成已执行）");
        assertFalse(data.path("planId").asText().isBlank(), "必须给句柄，否则无法执行");
        assertTrue(data.path("sql").asText().length() > 0, "确认卡要能看到将要执行的 SQL");
        assertTrue(data.path("rows").size() == 0, "预览不该带回数据");

        // ★ 关键断言：没有新增 query_log。
        assertEquals(before, queryLogCount(),
                "预览绝不能写 query_log：它是准确度统计的分母，记进去会同时污染三项指标");
    }

    @Test
    void previewWithoutQuestionIs400() throws Exception {
        MvcResult r = perform(ask -> ask.content("{\"datasetCode\":\"" + DATASET + "\",\"question\":\"\"}"),
                "/api/ask/preview");
        assertEquals(400, r.getResponse().getStatus());
    }

    @Test
    void previewOnForeignDatasetIs404() throws Exception {
        // t101_dataset 属于租户 101
        MvcResult r = preview("t101_dataset", QUESTION);
        assertEquals(404, r.getResponse().getStatus(),
                "越权与不存在同一回答：403 会确认编码存在，而编码是可猜的");
    }

    // execute

    @Test
    void executeRunsTheConfirmedPlan() throws Exception {
        JsonNode preview = json(preview(QUESTION)).path("data");
        String planId = preview.path("planId").asText();
        String previewSql = preview.path("sql").asText();

        long before = queryLogCount();
        MvcResult r = perform(b -> b.content("{\"planId\":\"" + planId + "\"}"), "/api/ask/execute");
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        JsonNode data = json(r).path("data");
        // executed 了才是 answered/empty，不该还是 preview
        assertTrue("answered".equals(data.path("status").asText())
                        || "empty".equals(data.path("status").asText()),
                "执行后状态不该是 preview：" + data.path("status").asText());
        assertEquals(previewSql, data.path("sql").asText(),
                "执行的必须是确认过的那一版 SQL（重算会让模型随机性把两者拉开）");

        // 执行要记日志：这是一次真实查询
        assertEquals(before + 1, queryLogCount(), "执行必须写 query_log");
    }

    @Test
    void executeWithUnknownPlanIdIs404or400() throws Exception {
        MvcResult r = perform(b -> b.content("{\"planId\":\"no-such-plan-zz\"}"), "/api/ask/execute");
        assertTrue(r.getResponse().getStatus() == 404 || r.getResponse().getStatus() == 400,
                "无效句柄要给 4xx，不能当成正常执行；实际=" + r.getResponse().getStatus());
    }

    @Test
    void executeWithoutPlanIdIsRejected() throws Exception {
        MvcResult r = perform(b -> b.content("{}"), "/api/ask/execute");
        assertEquals(400, r.getResponse().getStatus());
    }

    @Test
    void planIdBoundToTenant() throws Exception {
        // 租户 100 预览
        String planId = json(preview(QUESTION)).path("data").path("planId").asText();

        // 租户 101 拿同一个句柄执行 → 必须失败
        String otherToken = AdminSessions.tenantUserAllPerms(sessionPort, 101L);
        try {
            MvcResult r = mockMvc.perform(post("/api/ask/execute")
                    .header("Authorization", "Bearer " + otherToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"planId\":\"" + planId + "\"}")).andReturn();
            assertTrue(r.getResponse().getStatus() == 404 || r.getResponse().getStatus() == 400,
                    "句柄必须绑定租户：不绑的话拿到别人的 planId 就能执行别人的查询；实际="
                            + r.getResponse().getStatus());
        } finally {
            sessionPort.remove(otherToken);
        }
    }

    @Test
    void planStoreReportsMissingAfterRemoval() {
        // 直接验端口：过期/删掉的句柄必须查不到。
        String planId = planStore.save(IPlanStorePort.StoredPlan.builder()
                .tenantId(OWNER).datasourceId(1L).sql("select 1")
                .params(Map.of()).selectColumns(java.util.List.of("c"))
                .datasetCode(DATASET).question("q").createdAt(System.currentTimeMillis())
                .build());
        assertTrue(planStore.load(planId, OWNER).isPresent());
        // 别的租户取不到
        assertTrue(planStore.load(planId, 101L).isEmpty(), "跨租户必须取不到");
        // 平台超管（tenantId=0）可以取：他的职责就是跨租户运维， 与"超管可问任意租户的数据集"是同一条规则。
        assertTrue(planStore.load(planId, 0L).isPresent(), "超管应能跨租户取用 planId");
    }

    // stream

    @Test
    void streamConfirmedAcceptsValidPlan() throws Exception {
        String planId = json(preview(QUESTION)).path("data").path("planId").asText();

        MvcResult r = mockMvc.perform(post("/api/ask/stream/confirmed")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planId\":\"" + planId + "\"}")).andReturn();

        // ★ 这里只断言"接受了这个句柄"，不断言流内容。
        assertEquals(200, r.getResponse().getStatus(),
                "有效句柄应当开流；实际=" + r.getResponse().getStatus());
        // Content-Type 在 MockMvc 下也是 null（异步响应头尚未提交）， 所以这里只验"没在开流前就被拒"。
    }

    @Test
    void streamWithInvalidPlanReturns4xxBeforeStreaming() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/ask/stream/confirmed")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planId\":\"no-such-plan-zz\"}")).andReturn();
        int status = r.getResponse().getStatus();
        assertTrue(status == 404 || status == 400,
                "无效句柄要在开流之前返回 4xx——开了流再发 fail 帧，前端分不清"
                        + "『计划过期』和『执行失败』，而前者重试没用；实际=" + status);
    }

    // 辅助

    private MvcResult preview(String question) throws Exception {
        return preview(DATASET, question);
    }

    private MvcResult preview(String datasetCode, String question) throws Exception {
        // 手工拼 JSON 而不是 writeValueAsString：后者抛受检异常， 在这条 lambda 里要额外包 try/catch，反而让辅助方法更难读
        return perform(b -> b.content("{\"datasetCode\":\"" + datasetCode
                + "\",\"question\":\"" + question + "\"}"), "/api/ask/preview");
    }

    private MvcResult perform(java.util.function.Consumer<MockHttpServletRequestBuilder> customizer,
                              String url) throws Exception {
        MockHttpServletRequestBuilder b = post(url)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON);
        customizer.accept(b);
        return mockMvc.perform(b).andReturn();
    }

    private long queryLogCount() throws Exception {
        try (java.sql.Connection c = dataSource.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "SELECT count(*) FROM query_log WHERE dataset_id = ?")) {
            ps.setString(1, DATASET);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8));
    }
}
