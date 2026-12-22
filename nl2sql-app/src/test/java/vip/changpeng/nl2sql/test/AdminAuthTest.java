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
import vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort;
import vip.changpeng.nl2sql.domain.identity.model.valobj.LoginUserVO;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 鉴权矩阵：登录、会话、权限点、租户边界。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class AdminAuthTest {

    /** 库里真实存在的用户（密码都是 RuoYi 默认 admin123） */
    private static final String ADMIN = "admin";

    private static final String TENANT_ADMIN = "t_admin";

    private static final String ASKER = "t_asker";

    private static final String PASSWORD = "admin123";

    private static final String LOGIN = "/api/admin/auth/login";

    private static final String APPS = "/api/admin/apps";

    private static final String TENANTS = "/api/admin/tenants";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ISessionPort sessionPort;

    private String adminToken;

    @BeforeEach
    void login() throws Exception {
        adminToken = loginAs(ADMIN, PASSWORD);
    }

    @AfterEach
    void logoutAll() {
        // 不清理的话，会话留在 Redis 里，下一个测试的 token 前缀相同容易串
        sessionPort.remove(adminToken);
    }

    // 登录

    @Test
    void loginSucceedsAndReturnsIdentityAndPermissions() throws Exception {
        MvcResult r = mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(ADMIN, PASSWORD))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode data = json(r).path("data");
        assertFalse(data.path("token").asText().isBlank(), "必须下发会话令牌");
        assertEquals(ADMIN, data.path("userName").asText());
        assertEquals(0, data.path("tenantId").asLong(), "超管的租户是 0（平台）");
        assertTrue(data.path("superAdmin").asBoolean());
        assertTrue(data.path("permissions").size() > 0, "要回权限点，前端才能控菜单");
        // 密码绝不能出现在响应里
        assertFalse(r.getResponse().getContentAsString().contains(PASSWORD));
        assertFalse(r.getResponse().getContentAsString().contains("$2a$"), "哈希也不能出去");
    }

    @Test
    void wrongPasswordAndUnknownUserAreIndistinguishable() throws Exception {
        MvcResult wrongPwd = mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(ADMIN, "not-the-password"))).andReturn();
        MvcResult noUser = mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("no_such_user_zz", "whatever"))).andReturn();

        assertEquals(wrongPwd.getResponse().getStatus(), noUser.getResponse().getStatus(),
                "密码错与用户不存在必须同一个状态码，否则登录接口变成用户枚举器");
        assertEquals(json(wrongPwd).path("error").asText(), json(noUser).path("error").asText(),
                "文案也必须一致");
        assertEquals("用户名或密码错误", json(noUser).path("error").asText());
        assertEquals(401, noUser.getResponse().getStatus(),
                "凭据错误是 401：前端按 401 跳登录页，按 400 只会弹『参数不对』");
    }

    @Test
    void loginRequiresBody() throws Exception {
        MvcResult r = mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        assertEquals(400, r.getResponse().getStatus(),
                "空参数不能落到『用户名或密码错误』——那句会让人以为填错了");
    }

    // 未登录

    @Test
    void noTokenIs401() throws Exception {
        // 这个测试类的 mockMvc 没有 装 AdminMockMvc 包装（它要验的正是"不带令牌"）， 所以直接发请求就等于是未登录状态
        MvcResult r = mockMvc.perform(get(APPS)).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        assertEquals("UNAUTHORIZED", json(r).path("stage").asText());
        assertFalse(json(r).path("hint").asText().isBlank(), "hint 要告诉对方下一步做什么");
    }

    @Test
    void rawRequestWithoutTokenIs401() throws Exception {
        MvcResult r = rawMvc().perform(get(APPS)).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        assertEquals("UNAUTHORIZED", json(r).path("stage").asText());
        assertFalse(json(r).path("hint").asText().isBlank(), "hint 要告诉对方下一步做什么");
    }

    @Test
    void badTokenIsSame401() throws Exception {
        MvcResult r = rawMvc().perform(get(APPS)
                .header("Authorization", "Bearer not-a-real-token")).andReturn();
        assertEquals(401, r.getResponse().getStatus(),
                "过期 / 登出 / 乱码必须同一个回答，分开说会把它变成令牌探测器");
    }

    // 权限点

    @Test
    void askerHasNoPermissionAndGets403() throws Exception {
        // t_asker 在库里没有任何权限点（纯提问用户）
        String token = loginAs(ASKER, PASSWORD);
        try {
            MvcResult r = rawMvc().perform(get(APPS)
                    .header("Authorization", "Bearer " + token)).andReturn();
            assertEquals(403, r.getResponse().getStatus(), "无权限点必须 403");
            JsonNode failure = json(r);
            assertEquals("FORBIDDEN", failure.path("stage").asText());
            assertTrue(failure.path("error").asText().contains("nl2sql:app:list"),
                    "error 要点名缺哪个权限点：" + failure.path("error").asText());
        } finally {
            sessionPort.remove(token);
        }
    }

    @Test
    void tenantAdminHasLimitedPermissions() throws Exception {
        // t_admin 有 44 个点，含 app:list 但不含 tenant:list
        String token = loginAs(TENANT_ADMIN, PASSWORD);
        try {
            MvcResult apps = rawMvc().perform(get(APPS)
                    .header("Authorization", "Bearer " + token)).andReturn();
            assertEquals(200, apps.getResponse().getStatus(), "业务管理员能看到应用列表");

            MvcResult tenants = rawMvc().perform(get(TENANTS)
                    .header("Authorization", "Bearer " + token)).andReturn();
            // 两道门：权限点 + 超管闸门。
            assertTrue(tenants.getResponse().getStatus() == 403 || tenants.getResponse().getStatus() == 404,
                    "租户管理员不该能管租户，实际=" + tenants.getResponse().getStatus());
        } finally {
            sessionPort.remove(token);
        }
    }

    @Test
    void logoutInvalidatesTokenImmediately() throws Exception {
        String token = loginAs(ADMIN, PASSWORD);
        assertEquals(200, rawMvc().perform(get(APPS)
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());

        rawMvc().perform(post("/api/admin/auth/logout")
                .header("Authorization", "Bearer " + token)).andReturn();

        assertEquals(401, rawMvc().perform(get(APPS)
                        .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus(),
                "登出后同一 token 必须立即失效，不能等过期");
    }

    @Test
    void logoutIsIdempotent() throws Exception {
        String token = loginAs(ADMIN, PASSWORD);
        // 第二次登出也 200：前端在 token 已失效时仍会调一次，401 只会弹一个没人看得懂的错
        assertEquals(200, rawMvc().perform(post("/api/admin/auth/logout")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());
        assertEquals(200, rawMvc().perform(post("/api/admin/auth/logout")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());
    }

    // 提权防护

    @Test
    void tenantAdminCannotGetPlatformViewByOmittingHeader() throws Exception {
        // 开放平台的写法：不带 X-Acting-Tenant = 平台视角。
        String token = loginAs(TENANT_ADMIN, PASSWORD);
        try {
            MvcResult r = rawMvc().perform(get(APPS)
                    .header("Authorization", "Bearer " + token)).andReturn();
            assertEquals(200, r.getResponse().getStatus());
            JsonNode list = json(r).path("data");
            for (JsonNode row : list) {
                assertEquals(1, row.path("tenantId").asLong(),
                        "不带头也必须只看自己租户（旧实现曾存在越权风险，必须由登录鉴权关闭）");
            }
        } finally {
            sessionPort.remove(token);
        }
    }

    @Test
    void tenantAdminCannotSwitchToAnotherTenant() throws Exception {
        String token = loginAs(TENANT_ADMIN, PASSWORD);
        try {
            MvcResult r = rawMvc().perform(get(APPS)
                    .header("Authorization", "Bearer " + token)
                    .header("X-Acting-Tenant", "999")).andReturn();
            assertTrue(r.getResponse().getStatus() == 404 || r.getResponse().getStatus() == 403,
                    "非超管不能切租户，实际=" + r.getResponse().getStatus());
        } finally {
            sessionPort.remove(token);
        }
    }

    @Test
    void superAdminCanSeeAllTenants() throws Exception {
        JsonNode list = json(withAdmin(get(APPS))).path("data");
        assertNotNull(list, "超管看全部应用");
        JsonNode tenants = json(withAdmin(get(TENANTS))).path("data");
        assertTrue(tenants.size() >= 1, "超管能看租户列表");
    }

    /** 带上超管令牌发请求，返回 MvcResult */
    private MvcResult withAdmin(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b)
            throws Exception {
        return mockMvc.perform(b.header("Authorization", "Bearer " + adminToken)).andReturn();
    }

    @Test
    void superAdminBypassesPermissionPointsButNotTenantGate() throws Exception {
        // 超管绕过权限点（admin 角色在库里只挂了 62 个点，若只按点判会缺 32 个）
        JsonNode me = json(withAdmin(get("/api/admin/auth/getInfo"))).path("data");
        assertTrue(me.path("superAdmin").asBoolean());

        // 但租户边界仍在：roles 的 canAct 由各用例实现，这里验"超管切到具体租户"能生效
        MvcResult r = withAdmin(get(APPS).header("X-Acting-Tenant", "1"));
        assertEquals(200, r.getResponse().getStatus());
        for (JsonNode row : json(r).path("data")) {
            assertEquals(1, row.path("tenantId").asLong(), "切到租户 1 后只看租户 1");
        }
    }

    // 会话

    @Test
    void sessionCarriesTenantAndSuperFlag() {
        // 直接验会话端口：登录链路的另一半在这里，界面测不到
        String token = AdminSessions.tenantUser(sessionPort, 42L, Set.of("a"));
        try {
            LoginUserVO loaded = sessionPort.load(token).orElseThrow();
            assertEquals(42L, loaded.getTenantId());
            assertFalse(loaded.isSuperAdmin());
            assertFalse(loaded.platformView());
        } finally {
            sessionPort.remove(token);
        }
    }

    @Test
    void expiredOrRemovedSessionReturnsEmpty() {
        String token = AdminSessions.superAdmin(sessionPort);
        assertTrue(sessionPort.load(token).isPresent());
        sessionPort.removeAllOf(1L);
        assertTrue(sessionPort.load(token).isEmpty(), "踢人之后会话必须查不到");
    }

    // 租户 CRUD（超管专属）

    @Test
    void tenantCrudIsSuperAdminOnly() throws Exception {
        String code = "zz_p8_tenant";
        try {
            MvcResult created = mockMvc.perform(post(TENANTS)
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"tenantCode\":\"" + code + "\",\"tenantName\":\"探针租户\","
                            + "\"maxDatasources\":10,\"maxDatasets\":10,\"openAppQuota\":2}"))
                    .andReturn();
            assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
            long tenantId = json(created).path("data").path("tenantId").asLong();
            assertTrue(tenantId > 0);
            assertTrue(json(created).path("data").path("available").asBoolean());

            // 编码重复 → 409
            MvcResult dup = mockMvc.perform(post(TENANTS)
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"tenantCode\":\"" + code + "\",\"tenantName\":\"重复\"}")).andReturn();
            assertEquals(409, dup.getResponse().getStatus());

            // 编码不可改
            MvcResult rename = mockMvc.perform(put(TENANTS + "/" + tenantId)
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"tenantCode\":\"zz_other\",\"tenantName\":\"改名\"}")).andReturn();
            assertEquals(400, rename.getResponse().getStatus(),
                    "租户编码是归属锚点，改了老数据会查不到");

            // 停用
            MvcResult disabled = mockMvc.perform(put(TENANTS + "/" + tenantId + "/status")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"1\"}")).andReturn();
            assertEquals(200, disabled.getResponse().getStatus());
            assertFalse(json(disabled).path("data").path("available").asBoolean(),
                    "停用后 available 必须是 false");
        } finally {
            cleanTenant(code);
        }
    }

    // 辅助

    private String loginAs(String userName, String password) throws Exception {
        MvcResult r = rawMvc().perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(userName, password))).andReturn();
        assertEquals(200, r.getResponse().getStatus(),
                userName + " 登录失败：" + r.getResponse().getContentAsString());
        return json(r).path("data").path("token").asText();
    }

    private MockMvc rawMvc() {
        return mockMvc;
    }

    private String body(String userName, String password) throws Exception {
        return objectMapper.writeValueAsString(java.util.Map.of(
                "userName", userName, "password", password));
    }

    private void cleanTenant(String code) throws Exception {
        try (java.sql.Connection c = dataSource.getConnection()) {
            try (java.sql.PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM sys_tenant WHERE tenant_code = ?")) {
                ps.setString(1, code);
                ps.executeUpdate();
            }
        }
    }

    @Autowired
    private javax.sql.DataSource dataSource;

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8));
    }
}
