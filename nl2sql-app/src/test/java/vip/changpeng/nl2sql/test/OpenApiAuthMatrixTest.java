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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vip.changpeng.nl2sql.domain.openapi.adapter.port.ISecretHashPort;
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 开放平台鉴权矩阵（真实 PG + 真实 Redis 16379）。 */
@SpringBootTest(properties = {
        "nl2sql.embedding.provider=hash",
        "nl2sql.llm.provider=scripted"
})
@AutoConfigureMockMvc
class OpenApiAuthMatrixTest {

    private static final String CLIENT_ID = "zz_open_probe_client";

    private static final String SECRET = "zz_open_probe_secret_2026";

    private static final String NAME = "zz_open_probe";

    private static final String DATASET = "t100_erp";

    private static final String SCOPES = "ask:query ask:stream";

    /** 一个 注册过但已停用 的租户。 */
    private static final long DEAD_TENANT = 999888777L;

    private static final String PING = "/openapi/v1/ping";

    private static final String PROFILE = "/openapi/v1/profile";

    private static final String TOKEN = "/openapi/v1/oauth/token";

    private static final String REVOKE = "/openapi/v1/oauth/revoke";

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

    private long appId;

    @BeforeEach
    void prepare() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM open_app WHERE client_id = ? OR name = ?")) {
                ps.setString(1, CLIENT_ID);
                ps.setString(2, NAME);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO open_app (tenant_id, name, client_id, secret_hash, secret_prefix, "
                            + "dataset_code, scopes, qps, status, del_flag) "
                            + "VALUES (0, ?, ?, ?, ?, ?, ?, 5, '0', '0') RETURNING id")) {
                ps.setString(1, NAME);
                ps.setString(2, CLIENT_ID);
                ps.setString(3, secrets.hash(SECRET));
                ps.setString(4, "zz_probe");
                ps.setString(5, DATASET);
                ps.setString(6, SCOPES);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next(), "探针应用必须插入成功");
                    appId = rs.getLong(1);
                }
            }
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        // 先清 Redis 再删行：反过来会在"删行失败"时留下一批还活着的令牌
        tokens.revokeAll(appId);
        redis.delete("openapi:qps:" + appId);
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM open_app WHERE client_id = ? OR name = ?")) {
            ps.setString(1, CLIENT_ID);
            ps.setString(2, NAME);
            ps.executeUpdate();
        }
        // 停用探针租户也要清：留着会让下一个测试里"某个租户停用"的状态莫名存在
        execute("DELETE FROM sys_tenant WHERE tenant_code = 'zz_dead_tenant'");
    }

    // 401 / 403

    @Test
    void noTokenIs401WithThreePartEnvelope() throws Exception {
        MvcResult r = mockMvc.perform(get(PING)).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        JsonNode body = body(r);
        assertEquals("UNAUTHORIZED", body.get("stage").asText());
        assertFalse(body.get("error").asText().isBlank());
        assertFalse(body.get("hint").asText().isBlank(), "hint 里要有下一步做什么，否则对接方只能开工单");
        assertNotNull(r.getResponse().getHeader("X-Request-Id"));
    }

    @Test
    void badTokenIs401SameStage() throws Exception {
        MvcResult r = mockMvc.perform(get(PING).header("Authorization", "Bearer oat_not_a_real_token"))
                .andReturn();
        assertEquals(401, r.getResponse().getStatus());
        assertEquals("UNAUTHORIZED", body(r).get("stage").asText(),
                "过期、被吊销、乱码必须是同一个回答，分开说会把这里变成令牌探测器");
    }

    // OAuth

    @Test
    void issueTokenFollowsRfc6749() throws Exception {
        MvcResult r = mockMvc.perform(issue(CLIENT_ID, SECRET)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = body(r);
        assertTrue(body.get("access_token").asText().startsWith("oat_"));
        assertEquals("Bearer", body.get("token_type").asText());
        assertTrue(body.get("expires_in").asLong() > 0);
        assertEquals("ask:query ask:stream", body.get("scope").asText());
        assertTrue(r.getResponse().getHeader("Cache-Control").contains("no-store"));
        assertFalse(body.has("stage"), "OAuth 成功响应里不该出现业务错误的 stage");
    }

    @Test
    void invalidClientUsesRfcEnvelopeNotBusinessOne() throws Exception {
        MvcResult r = mockMvc.perform(issue(CLIENT_ID, "wrong_secret")).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        JsonNode body = body(r);
        assertEquals("invalid_client", body.get("error").asText());
        assertFalse(body.get("error_description").asText().isBlank());
        assertFalse(body.has("stage"), "标准客户端库按 error 分支；混入三段式会让它读不到 error");
    }

    @Test
    void wrongGrantTypeIs400() throws Exception {
        MvcResult r = mockMvc.perform(post(TOKEN).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "password")
                .param("client_id", CLIENT_ID)
                .param("client_secret", SECRET)).andReturn();
        assertEquals(400, r.getResponse().getStatus());
        assertEquals("invalid_request", body(r).get("error").asText());
    }

    @Test
    void basicCredentialsAlsoWork() throws Exception {
        String basic = Base64.getEncoder().encodeToString(
                (CLIENT_ID + ":" + SECRET).getBytes(StandardCharsets.UTF_8));
        MvcResult r = mockMvc.perform(post(TOKEN).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("Authorization", "Basic " + basic)
                .param("grant_type", "client_credentials")).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertTrue(body(r).get("access_token").asText().startsWith("oat_"));
    }

    @Test
    void deadTenantIs403Not401() throws Exception {
        deadTenant();
        MvcResult r = mockMvc.perform(issue(CLIENT_ID, SECRET)).andReturn();
        assertEquals(403, r.getResponse().getStatus(),
                "401 会让对接方陷入『换一张、401、再换』，而正确动作是找平台续期");
        assertEquals("unauthorized_client", body(r).get("error").asText());
    }

    @Test
    void disabledAppCannotGetToken() throws Exception {
        execute("UPDATE open_app SET status = '1' WHERE id = " + appId);
        MvcResult r = mockMvc.perform(issue(CLIENT_ID, SECRET)).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        assertEquals("invalid_client", body(r).get("error").asText());
    }

    // 业务端点

    @Test
    void pingEchoesDomainFromTokenOnly() throws Exception {
        String token = freshToken();
        MvcResult r = mockMvc.perform(get(PING)
                        .header("Authorization", "Bearer " + token)
                        // 试图用参数换域：必须被忽略，且不能被静默当成生效
                        .param("datasetCode", "zzz_other_dataset"))
                .andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = body(r);
        assertEquals("ok", body.get("status").asText());
        assertEquals(DATASET, body.get("datasetCode").asText());
        assertEquals(NAME, body.get("appName").asText());
        assertTrue(body.get("serverTime").asLong() > 0);
        assertNotNull(r.getResponse().getHeader("X-Token-Expires-In"));
        assertNotNull(r.getResponse().getHeader("X-Request-Id"));
    }

    @Test
    void profileReturnsBackendDefaultsAndNoSecrets() throws Exception {
        String token = freshToken();
        MvcResult r = mockMvc.perform(get(PROFILE)
                .header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode body = body(r);
        assertEquals(DATASET, body.get("datasetCode").asText());
        assertEquals(SCOPES, body.get("scope").asText());
        // 三列库里为 NULL，必须已由后端兜底填好（前端包早发出去了，改默认文案不能靠发版）
        assertFalse(body.get("uiTitle").asText().isBlank());
        assertFalse(body.get("uiWelcome").asText().isBlank());
        assertFalse(body.get("uiPlaceholder").asText().isBlank());
        assertFalse(body.has("secretHash"));
        assertFalse(body.has("secret"));
        assertFalse(body.has("accessToken"));
    }

    @Test
    void revokeMakesTokenUnusable() throws Exception {
        String token = freshToken();
        MvcResult revoked = mockMvc.perform(post(REVOKE)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", token)).andReturn();
        assertEquals(200, revoked.getResponse().getStatus());
        assertEquals(0, revoked.getResponse().getContentLength(), "RFC 7009：一律 200 空 body，不做令牌探测");

        MvcResult after = mockMvc.perform(get(PING)
                .header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(401, after.getResponse().getStatus());
    }

    @Test
    void optionsPreflightIsNotBlocked() throws Exception {
        MvcResult r = mockMvc.perform(options(PING)).andReturn();
        int status = r.getResponse().getStatus();
        assertFalse(status == 401 || status == 403,
                "预检不带 Authorization；拦下来会让所有跨域调用在 OPTIONS 阶段就死了");
    }

    // 辅助

    private MockHttpServletRequestBuilder issue(String clientId, String secret) {
        return post(TOKEN).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials")
                .param("client_id", clientId)
                .param("client_secret", secret);
    }

    private String freshToken() throws Exception {
        MvcResult r = mockMvc.perform(issue(CLIENT_ID, SECRET)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r).get("access_token").asText();
    }

    private void deadTenant() throws Exception {
        // 真的插一个停用的租户：本测试验的是"停用 → 403"，不是"未注册 → 403"
        execute("INSERT INTO sys_tenant (tenant_id, tenant_code, tenant_name, status, "
                + "max_datasources, max_datasets, open_app_quota) "
                + "VALUES (" + DEAD_TENANT + ", 'zz_dead_tenant', '已停用探针', '1', 5, 5, 5) "
                + "ON CONFLICT (tenant_id) DO UPDATE SET status = '1'");
        execute("UPDATE open_app SET tenant_id = " + DEAD_TENANT + " WHERE id = " + appId);
    }

    private void execute(String sql) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.executeUpdate();
        }
    }

    private JsonNode body(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString());
    }
}
