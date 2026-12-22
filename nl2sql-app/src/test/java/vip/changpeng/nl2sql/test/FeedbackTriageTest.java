package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 反馈与问题队列（反馈与问题队列）。 */
@SpringBootTest
@AutoConfigureMockMvc
class FeedbackTriageTest {

    private static final String PROBE_DATASET = "zzz_feedback_probe";

    private static final long PROBE_TENANT = 997L;

    private static final long OTHER_TENANT = 999L;

    private static final String HEADER = "X-Acting-Tenant";

    @Autowired
    private MockMvc rawMvc;

    /** 接入登录鉴权之后 /api/admin/ 需要登录会话。 */
    private AdminMockMvc mockMvc;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort sessionPort;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void prepareDataset() throws Exception {
        // 造一个超管会话：既有测试都在写"平台视角"的用例（原先靠不带 X-Acting-Tenant 取得）
        mockMvc = new AdminMockMvc(rawMvc);
        mockMvc.useToken(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort));

        deleteProbeRows();
        long datasourceId = anyDatasourceId();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO dataset (code, name, datasource_id, status, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', '反馈探针', " + datasourceId
                    + ", 'active', " + PROBE_TENANT + ")");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("问答面的普通用户能提交反馈：不要处置权限，越权仍是 404，未登录 401")
    void askFaceFeedbackNeedsNoTriagePerm() throws Exception {
        long own = insertLog(PROBE_TENANT, "OK");
        // 空权限集：处置队列那些权限一个都没有，只有"能问答"
        String asker = AdminSessions.tenantUser(sessionPort, PROBE_TENANT, java.util.Set.of());

        org.springframework.mock.web.MockHttpServletResponse ok =
                askFeedbackRaw(asker, own, "WRONG_ANSWER");
        assertEquals(200, ok.getStatus(), "普通用户提交反馈被拒了：" + ok.getContentAsString());
        assertEquals("WRONG_ANSWER", readData(ok.getContentAsString()).path("verdict").asText());
        assertEquals(1, feedbackCount(own), "反馈没落库");

        // 别人的日志：与"不存在"同一个回答（403 等于确认这条 id 存在）
        long foreign = insertLog(OTHER_TENANT, "OK");
        assertEquals(404, askFeedbackRaw(asker, foreign, "WRONG_ANSWER").getStatus(),
                "越权提交没有与「不存在」同一个回答");

        // 没登录：问答面的门必须挡住（这条路径不靠 @RequirePerm，靠过滤器）
        assertEquals(401, askFeedbackRaw(null, own, "GOOD").getStatus(),
                "匿名能打反馈，queryLogId 就成了可枚举的");
    }

    @Test
    @DisplayName("同一判断重复提交是幂等的：不新增行，但会更新说明")
    void submitIsIdempotent() throws Exception {
        long logId = insertLog(PROBE_TENANT, "OK");

        submit(logId, "WRONG_CALIBER", "含了退款", null);
        JsonNode second = submit(logId, "wrong_caliber", "含了退款、漏了运费", null);

        assertEquals(1, feedbackCount(logId), "重复提交新增了行——唯一索引 (query_log_id, verdict) 没起作用");
        assertEquals("含了退款、漏了运费", second.path("data").path("comment").asText(),
                "第二次的说明没覆盖上一次");
    }

    @Test
    @DisplayName("不同判断可以并存：答错了与太慢是两件独立的事")
    void differentVerdictsCoexist() throws Exception {
        long logId = insertLog(PROBE_TENANT, "OK");

        submit(logId, "GOOD", null, null);
        submit(logId, "WRONG_ANSWER", null, null);

        assertEquals(2, feedbackCount(logId));
        JsonNode list = readData(mockMvc.perform(get("/api/admin/feedback").param("queryLogId", String.valueOf(logId)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(2, list.size());
        assertNotNull(list.get(0).path("verdictInfo").asText());
    }

    @Test
    @DisplayName("越权提交反馈：404，与「日志不存在」同一个回答")
    void crossTenantSubmitIsRejected() throws Exception {
        long logId = insertLog(OTHER_TENANT, "OK");

        JsonNode failure = submitRaw(logId, "WRONG_CALIBER", null, PROBE_TENANT);

        assertEquals("NOT_FOUND", failure.path("stage").asText(),
                "越权必须与「不存在」同形——403 等于确认这条日志存在，可以拿状态码枚举别人的日志 id");
        assertEquals(0, feedbackCount(logId));
    }

    @Test
    @DisplayName("不认识的判断类型是 400，不兜底成某个判断")
    void unknownVerdictIsRejected() throws Exception {
        long logId = insertLog(PROBE_TENANT, "OK");

        JsonNode failure = submitRaw(logId, "FIXEDD", null, null);

        assertEquals("INPUT", failure.path("stage").asText());
        assertTrue(failure.path("hint").asText().contains("WRONG_CALIBER"),
                "提示里要给出可用取值，否则调用方只能猜");
        assertEquals(0, feedbackCount(logId));
    }

    @Test
    @DisplayName("队列按「被质疑」筛：outcome=OK 的口径错误必须在队列里")
    void queueIncludesOkOutcomeWithNegativeFeedback() throws Exception {
        long okButWrongCaliber = insertLog(PROBE_TENANT, "OK");
        long goodOnly = insertLog(PROBE_TENANT, "OK");
        submit(okButWrongCaliber, "WRONG_CALIBER", "口径不对", null);
        submit(goodOnly, "GOOD", "很好", null);

        JsonNode queue = queue(null);

        assertEquals(1, queue.size(), "队列应当只含被质疑的那一条");
        assertEquals(okButWrongCaliber, queue.get(0).path("id").asLong());
        assertEquals("OK", queue.get(0).path("outcome").asText(),
                "口径错误恰恰是 outcome=OK 的那类——按 outcome<>'OK' 筛会把最贵的问题整批漏掉");
        assertEquals("WRONG_CALIBER", queue.get(0).path("verdicts").get(0).asText());
        assertEquals("NEW", queue.get(0).path("triageStatus").asText());
    }

    @Test
    @DisplayName("失败视角：outcome 非 OK 的日志必须可见，哪怕一条反馈都没有")
    void failedViewShowsSystemFailures() throws Exception {
        long crashed = insertLog(PROBE_TENANT, "FAILED");
        long empty = insertLog(PROBE_TENANT, "EMPTY");
        insertLog(PROBE_TENANT, "OK");

        JsonNode failed = queueOf("FAILED", null);

        assertEquals(2, failed.size(), "崩溃与空结果都没有可点的反馈按钮，只能靠 outcome 发现");
        boolean hasCrash = false;
        boolean hasEmpty = false;
        for (JsonNode item : failed) {
            hasCrash |= item.path("id").asLong() == crashed;
            hasEmpty |= item.path("id").asLong() == empty;
        }
        assertTrue(hasCrash && hasEmpty, "三个非 OK 结局里 FAILED 与 EMPTY 都要出现，实际：" + failed);
        assertEquals(0, queue(null).size(), "同一条日志不该因为没反馈就混进被质疑队列");
    }

    @Test
    @DisplayName("失败视角：OK 行不出现，哪怕它被人夸过")
    void failedViewExcludesOkOutcome() throws Exception {
        long normal = insertLog(PROBE_TENANT, "OK");
        submit(normal, "GOOD", null, null);

        assertEquals(0, queueOf("FAILED", null).size(), "被夸过的正常问答不是失败");
        assertEquals(0, queue(null).size(), "GOOD 不是负面判断，也不该进被质疑队列");
    }

    @Test
    @DisplayName("两个视角共用同一条处置状态机")
    void failedViewSharesTriageStateMachine() throws Exception {
        long crashed = insertLog(PROBE_TENANT, "FAILED");
        triage(crashed, "ACKED", "已在查日志", null);

        assertEquals(1, queueOf("FAILED", "ACKED").size(), "失败日志也要能被认领");
        assertEquals(0, queueOf("FAILED", "NEW").size(), "认领之后就不该再出现在待处理里");
    }

    @Test
    @DisplayName("视角取值不认识是 400，不兜底成被质疑")
    void unknownViewIsRejected() throws Exception {
        JsonNode failure = objectMapper.readTree(mockMvc.perform(get("/api/admin/query-logs/triage")
                        .param("datasetCode", PROBE_DATASET)
                        .param("view", "faild"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertEquals("INPUT", failure.path("stage").asText());
        assertTrue(failure.path("hint").asText().contains("FAILED"),
                "提示要给出可用取值——兜底成被质疑会让前端安静地看错一页");
    }

    @Test
    @DisplayName("队列不出网 SQL")
    void queueNeverExposesSql() throws Exception {
        long logId = insertLog(PROBE_TENANT, "OK");
        submit(logId, "WRONG_ANSWER", null, null);

        String raw = mockMvc.perform(get("/api/admin/query-logs/triage").param("datasetCode", PROBE_DATASET))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertFalse(raw.contains("sqlText") || raw.contains("sql_text"),
                "sql_text / ir 落库但绝不出管理接口（docs/db/admin/01 写死了这条）");
    }

    @Test
    @DisplayName("状态机：NEW→ACKED→FIXED 通，FIXED 之后不能改")
    void triageFollowsStateMachine() throws Exception {
        long logId = insertLog(PROBE_TENANT, "REFUSED");
        submit(logId, "WRONG_ANSWER", null, null);

        assertEquals("ACKED", triage(logId, "ACKED", "确认是缺指标", null).path("data")
                .path("triageStatus").asText());
        assertEquals("FIXED", triage(logId, "FIXED", "已补指标", null, "OPS-1").path("data")
                .path("triageStatus").asText());

        JsonNode blocked = triage(logId, "IGNORED", "算了", null);
        assertEquals("TRIAGE", blocked.path("stage").asText(),
                "终态还有出边，等于 FIXED 不再表示「这条真的好了」");
    }

    @Test
    @DisplayName("IGNORED 必须写理由，写了才放行")
    void ignoredRequiresNote() throws Exception {
        long logId = insertLog(PROBE_TENANT, "REFUSED");
        submit(logId, "WRONG_ANSWER", null, null);

        assertEquals("INPUT", triage(logId, "IGNORED", null, null).path("stage").asText());

        JsonNode ok = triage(logId, "IGNORED", "用户问了域外的问题", null);
        assertEquals("IGNORED", ok.path("data").path("triageStatus").asText());
        assertEquals("用户问了域外的问题", ok.path("data").path("triageNote").asText());
    }

    @Test
    @DisplayName("流转后状态筛选生效：按 FIXED 查不到 NEW 的行")
    void triageFilterWorks() throws Exception {
        long fixed = insertLog(PROBE_TENANT, "OK");
        long pending = insertLog(PROBE_TENANT, "OK");
        submit(fixed, "WRONG_CALIBER", null, null);
        submit(pending, "WRONG_CALIBER", null, null);
        triage(fixed, "FIXED", "已改口径", null);

        JsonNode fixedOnly = queue("FIXED");
        assertEquals(1, fixedOnly.size());
        assertEquals(fixed, fixedOnly.get(0).path("id").asLong());

        JsonNode newOnly = queue("NEW");
        assertEquals(1, newOnly.size());
        assertEquals(pending, newOnly.get(0).path("id").asLong());
    }

    @Test
    @DisplayName("越权流转：404，且状态没变")
    void crossTenantTriageIsRejected() throws Exception {
        long logId = insertLog(OTHER_TENANT, "OK");
        submit(logId, "WRONG_CALIBER", null, null);

        JsonNode failure = triage(logId, "FIXED", "偷偷改掉", PROBE_TENANT);
        assertEquals("NOT_FOUND", failure.path("stage").asText());
        assertEquals("NEW", currentTriageStatus(logId));
    }

    // 请求封装

    /** 期望成功的提交：失败时把原始响应打出来，否则后面的计数断言只会报"expected 1 but was 0" */
    private JsonNode submit(long logId, String verdict, String comment, Long actingTenantId) throws Exception {
        JsonNode node = submitRaw(logId, verdict, comment, actingTenantId);
        assertEquals(200, node.path("code").asInt(), "提交反馈失败：" + node);
        return node;
    }

    private JsonNode submitRaw(long logId, String verdict, String comment, Long actingTenantId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("queryLogId", logId);
        body.put("verdict", verdict);
        if (comment != null) {
            body.put("comment", comment);
        }
        MockHttpServletRequestBuilder request = post("/api/admin/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (actingTenantId != null) {
            request.header(HEADER, actingTenantId);
        }
        return objectMapper.readTree(mockMvc.perform(request).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    /** 问答面的反馈提交（POST /api/feedback）。 */
    private org.springframework.mock.web.MockHttpServletResponse askFeedbackRaw(
            String token, long logId, String verdict) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("queryLogId", logId);
        body.put("verdict", verdict);
        body.put("comment", "问答面提交");
        MockHttpServletRequestBuilder request = post("/api/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            request = AdminSessions.auth(request, token);
        }
        return rawMvc.perform(request).andReturn().getResponse();
    }

    private JsonNode triage(long logId, String status, String note, Long actingTenantId) throws Exception {
        return triage(logId, status, note, actingTenantId, null);    }

    private JsonNode triage(long logId, String status, String note, Long actingTenantId, String fixRef)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        if (note != null) {
            body.put("note", note);
        }
        if (fixRef != null) {
            body.put("fixRef", fixRef);
        }
        MockHttpServletRequestBuilder request = patch("/api/admin/query-logs/" + logId + "/triage")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (actingTenantId != null) {
            request.header(HEADER, actingTenantId);
        }
        return objectMapper.readTree(mockMvc.perform(request).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode queue(String triageStatus) throws Exception {
        return queueOf(null, triageStatus);
    }

    private JsonNode queueOf(String view, String triageStatus) throws Exception {
        var request = get("/api/admin/query-logs/triage").param("datasetCode", PROBE_DATASET);
        if (view != null) {
            request.param("view", view);
        }
        if (triageStatus != null) {
            request.param("triage", triageStatus);
        }
        return readData(mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode readData(String raw) throws Exception {
        return objectMapper.readTree(raw).path("data");
    }

    // 探针数据

    private long insertLog(long tenantId, String outcome) throws Exception {
        String sql = "INSERT INTO query_log (dataset_id, tenant_id, question, outcome)"
                + " VALUES (?, ?, '探针问句', ?) RETURNING id";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, PROBE_DATASET);
            ps.setLong(2, tenantId);
            ps.setString(3, outcome);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private int feedbackCount(long logId) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT count(*) FROM query_feedback WHERE query_log_id = ?")) {
            ps.setLong(1, logId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private String currentTriageStatus(long logId) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT triage_status FROM query_log WHERE id = ?")) {
            ps.setLong(1, logId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private long anyDatasourceId() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT min(id) FROM datasource")) {
            if (rs.next() && rs.getObject(1) != null) {
                return rs.getLong(1);
            }
        }
        throw new IllegalStateException("探针需要一个已存在的数据源才能建数据集（dataset.datasource_id 有外键）");
    }

    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            // query_feedback 有 ON DELETE CASCADE，删日志即删反馈
            statement.executeUpdate("DELETE FROM query_log WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM dataset WHERE code = '" + PROBE_DATASET + "'");
        }
    }
}
