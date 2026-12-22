package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 开放平台业务接口四个业务端点的鉴权矩阵（真实 PG + 真实 Redis 16379 + scripted 模型档）。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class OpenApiBusinessEndpointTest {

    private static final String A_CLIENT = "zz_biz_probe_a";

    private static final String B_CLIENT = "zz_biz_probe_b";

    private static final String A_NAME = "zz_biz_probe_a";

    private static final String B_NAME = "zz_biz_probe_b";

    private static final String SECRET = "zz_biz_secret_2026";

    private static final String DATASET = "t100_erp";

    /** t100_erp 的真实归属租户。 */
    private static final long APP_TENANT = 100L;

    private static final String QUESTION = "一共有多少张销售订单";

    private static final String TOKEN_URL = "/openapi/v1/oauth/token";

    private static final String ASK_URL = "/openapi/v1/ask";

    private static final String STREAM_URL = "/openapi/v1/ask/stream";

    private static final String FEEDBACK_URL = "/openapi/v1/feedback";

    private static final String STATS_URL = "/openapi/v1/stats/usage";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ISecretHashPort secrets;

    @Autowired
    private IOpenApiTokenService tokens;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort sessionPort;

    private long appIdA;

    private long appIdB;

    @BeforeEach
    void prepare() throws Exception {
        cleanDatabase();
        String hash = secrets.hash(SECRET);
        appIdA = insertApp(A_NAME, A_CLIENT, hash, "ask:query ask:stream feedback:write stats:read");
        appIdB = insertApp(B_NAME, B_CLIENT, hash, "ask:query");
    }

    @AfterEach
    void cleanup() throws Exception {
        tokens.revokeAll(appIdA);
        tokens.revokeAll(appIdB);
        redis.delete("openapi:qps:" + appIdA);
        redis.delete("openapi:qps:" + appIdB);
        cleanDatabase();
    }

    // ask

    @Test
    void askWritesAppIdAndUserRefAndHidesInternalFields() throws Exception {
        MvcResult r = askAs(A_CLIENT, Map.of("question", QUESTION));
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = json(r);
        long logId = body.path("queryLogId").asLong();
        assertTrue(logId > 0, "没有 queryLogId 就没有反馈与用量的锚点");

        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT app_id, user_ref FROM query_log WHERE id = ?")) {
            ps.setLong(1, logId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(appIdA, rs.getLong(1), "query_log.app_id 必须来自令牌");
                assertEquals("user-42", rs.getString(2), "X-User-Ref 要落库");
            }
        }

        // 显式白名单：这四个字段绝不能带内容出去——否则第三方能拿到物理表结构 与 token 用量。
        for (String k : new String[]{"sql", "debug", "notes", "assumptions"}) {
            JsonNode v = body.path(k);
            assertTrue(v.isMissingNode() || v.isNull(),
                    "开放平台响应不该带内部字段 " + k + "，实际: " + v);
        }
        assertFalse(body.path("answer").asText().isBlank());
    }

    @Test
    void foreignDomainIs400NotSilentlyIgnored() throws Exception {
        MvcResult r = askAs(A_CLIENT, Map.of("question", QUESTION, "datasetCode", "zzz_other"));
        assertEquals(400, r.getResponse().getStatus());
        JsonNode body = json(r);
        assertEquals("INVALID_REQUEST", body.path("stage").asText());
        assertTrue(body.path("hint").asText().contains(DATASET));
    }

    @Test
    void sameDomainInBodyIsAccepted() throws Exception {
        MvcResult r = askAs(A_CLIENT, Map.of("question", QUESTION, "datasetCode", DATASET));
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
    }

    @Test
    void internalEndpointCannotForgeAppId() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "datasetCode", DATASET, "question", QUESTION, "appId", appIdB));
        // /api/ask 现在要登录：用该域归属租户的身份提问（等价于"租户 100 的员工在管理台提问"）
        MvcResult r = askAs(APP_TENANT, body).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        long logId = json(r).path("data").path("queryLogId").asLong();
        assertTrue(logId > 0);
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT app_id FROM query_log WHERE id = ?")) {
            ps.setLong(1, logId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                rs.getObject(1);
                assertTrue(rs.wasNull(), "@JsonIgnore 必须让内部端点无法把日志挂到别的应用上");
            }
        }
    }

    // scope

    @Test
    void missingScopeIs403AndNamesIt() throws Exception {
        MvcResult r = mockMvc.perform(get(STATS_URL)
                .header("Authorization", "Bearer " + token(B_CLIENT))).andReturn();
        assertEquals(403, r.getResponse().getStatus());
        JsonNode body = json(r);
        assertEquals("FORBIDDEN", body.path("stage").asText());
        assertTrue(body.path("error").asText().contains("stats:read"));
    }

    @Test
    void streamScopeGateRejectsWithoutStartingWorker() throws Exception {
        MvcResult r = mockMvc.perform(get(STREAM_URL)
                .param("question", QUESTION)
                .header("Authorization", "Bearer " + token(B_CLIENT))).andReturn();
        assertEquals(403, r.getResponse().getStatus());
        assertTrue(json(r).path("error").asText().contains("ask:stream"));
    }

    // feedback

    @Test
    void feedbackOnOwnLogSucceeds() throws Exception {
        long logId = askLogId(A_CLIENT);
        MvcResult r = feedback(A_CLIENT, logId);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = json(r);
        assertEquals(logId, body.path("queryLogId").asLong());
        assertEquals("WRONG_CALIBER", body.path("verdict").asText());
    }

    @Test
    void feedbackOnOtherAppsLogIs404Not403() throws Exception {
        long others = insertLogFor(appIdB);
        MvcResult r = feedback(A_CLIENT, others);
        assertEquals(404, r.getResponse().getStatus(),
                "403 等于确认这条日志存在，可以用来枚举别人的 id");
        assertEquals("NOT_FOUND", json(r).path("stage").asText());
    }

    @Test
    void feedbackOnUnknownLogIs404() throws Exception {
        assertEquals(404, feedback(A_CLIENT, 999999999L).getResponse().getStatus());
    }

    // stats

    @Test
    void statsOnlySeesOwnApp() throws Exception {
        insertLogFor(appIdB);
        insertLogFor(appIdB);
        askLogId(A_CLIENT);
        MvcResult r = mockMvc.perform(get(STATS_URL).param("days", "1")
                .header("Authorization", "Bearer " + token(A_CLIENT))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = json(r);
        assertEquals(appIdA, body.path("appId").asLong());
        assertEquals(1, body.path("total").asLong(), "B 的两条日志绝不能并进 A 的用量");
        assertEquals(1, body.path("ok").asLong() + body.path("refused").asLong()
                + body.path("empty").asLong() + body.path("clarify").asLong()
                + body.path("failed").asLong(), "结局计数之和要等于 total");
    }

    @Test
    void statsRejectsBadDays() throws Exception {
        String token = token(A_CLIENT);
        assertEquals(400, mockMvc.perform(get(STATS_URL).param("days", "abc")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());
        assertEquals(400, mockMvc.perform(get(STATS_URL).param("days", "999")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());
    }

    @Test
    void statsIgnoresAnyAppIdParameter() throws Exception {
        MvcResult r = mockMvc.perform(get(STATS_URL).param("days", "1")
                .param("appId", String.valueOf(appIdB))
                .header("Authorization", "Bearer " + token(A_CLIENT))).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        assertEquals(appIdA, json(r).path("appId").asLong(),
                "应用只能来自令牌；有 appId 参数就是读别家用量的洞");
    }

    // 辅助

    /** 用某个租户的登录身份打 /api/ask。 */
    private org.springframework.test.web.servlet.ResultActions askAs(long tenant, String json)
            throws Exception {
        String token = AdminSessions.tenantUserAllPerms(sessionPort, tenant);
        return mockMvc.perform(post("/api/ask")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MvcResult askAs(String clientId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(ASK_URL)
                .header("Authorization", "Bearer " + token(clientId))
                .header("X-User-Ref", "user-42")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andReturn();
    }

    private long askLogId(String clientId) throws Exception {
        MvcResult r = askAs(clientId, Map.of("question", QUESTION));
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        long id = json(r).path("queryLogId").asLong();
        assertTrue(id > 0);
        return id;
    }

    private MvcResult feedback(String clientId, long logId) throws Exception {
        return mockMvc.perform(post(FEEDBACK_URL)
                .header("Authorization", "Bearer " + token(clientId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"queryLogId\":" + logId + ",\"verdict\":\"WRONG_CALIBER\"}"))
                .andReturn();
    }

    private String token(String clientId) throws Exception {
        MvcResult r = mockMvc.perform(post(TOKEN_URL)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials")
                .param("client_id", clientId)
                .param("client_secret", SECRET)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json(r).path("access_token").asText();
    }

    private long insertApp(String name, String clientId, String hash, String scopes) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO open_app (tenant_id, name, client_id, secret_hash, secret_prefix, "
                             + "dataset_code, scopes, qps, status, del_flag) "
                             // 登录鉴权：应用归属必须与绑定域同租户，否则问答会被归属校验拒掉 （t100_erp 属于租户 100）
                             + "VALUES (" + APP_TENANT + ", ?, ?, ?, 'zz_biz', ?, ?, 5, '0', '0') RETURNING id")) {
            ps.setString(1, name);
            ps.setString(2, clientId);
            ps.setString(3, hash);
            ps.setString(4, DATASET);
            ps.setString(5, scopes);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong(1);
            }
        }
    }

    private long insertLogFor(long appId) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO query_log (dataset_id, tenant_id, app_id, user_ref, question, "
                             + "outcome, cache_hit) VALUES (?, 0, ?, 'someone', ?, 'OK', false) RETURNING id")) {
            ps.setString(1, DATASET);
            ps.setLong(2, appId);
            ps.setString(3, "别的应用的问句");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong(1);
            }
        }
    }

    private void cleanDatabase() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            String probeApps = "SELECT id FROM open_app WHERE client_id IN ('" + A_CLIENT + "','" + B_CLIENT + "')";
            exec(c, "DELETE FROM query_feedback WHERE query_log_id IN "
                    + "(SELECT id FROM query_log WHERE app_id IN (" + probeApps + "))");
            exec(c, "DELETE FROM query_log WHERE app_id IN (" + probeApps + ")");
            exec(c, "DELETE FROM open_app WHERE client_id IN ('" + A_CLIENT + "','" + B_CLIENT + "') "
                    + "OR name IN ('" + A_NAME + "','" + B_NAME + "')");
        }
    }

    private void exec(Connection c, String sql) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.executeUpdate();
        }
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString());
    }
}
