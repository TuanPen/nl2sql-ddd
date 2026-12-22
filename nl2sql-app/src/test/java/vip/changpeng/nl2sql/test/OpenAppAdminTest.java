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
import vip.changpeng.nl2sql.domain.openapi.service.IOpenApiTokenService;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 开放应用管理面（/api/admin/apps）的端到端矩阵。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class OpenAppAdminTest {

    private static final String HEADER = "X-Acting-Tenant";

    private static final String APPS = "/api/admin/apps";

    /** 探针租户：真实写入 sys_tenant，跑完删 */
    private static final long TENANT_A = 8801L;

    private static final long TENANT_B = 8802L;

    private static final String CODE_A = "t8801_erp";

    private static final String CODE_B = "t8802_erp";

    private static final String DS_A = "zz_app_ds_a";

    private static final String DS_B = "zz_app_ds_b";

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

    @Autowired
    private IOpenApiTokenService tokenService;

    @BeforeEach
    void prepare() throws Exception {
        // 造一个超管会话：既有测试都在写"平台视角"的用例（原先靠不带 X-Acting-Tenant 取得）
        mockMvc = new AdminMockMvc(rawMvc);
        mockMvc.useToken(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort));

        cleanup();
        exec("INSERT INTO sys_tenant (tenant_id, tenant_code, tenant_name, status, expire_at, "
                + "max_datasources, max_datasets, open_app_quota) VALUES "
                + "(" + TENANT_A + ", 'zz_t8801', '探针租户A', '0', NULL, 10, 10, 2)");
        exec("INSERT INTO sys_tenant (tenant_id, tenant_code, tenant_name, status, expire_at, "
                + "max_datasources, max_datasets, open_app_quota) VALUES "
                + "(" + TENANT_B + ", 'zz_t8802', '探针租户B', '0', NULL, 10, 10, 5)");
        // 两个租户各一个可用域（应用必须绑定同租户的域）
        long dsA = insertDatasource(DS_A, TENANT_A);
        long dsB = insertDatasource(DS_B, TENANT_B);
        insertDataset(CODE_A, "探针A", dsA, TENANT_A);
        insertDataset(CODE_B, "探针B", dsB, TENANT_B);
    }

    @AfterEach
    void cleanup() throws Exception {
        // 令牌先清：应用删了但 Redis 里还留着 token，会让下一个测试的 verify 命中脏数据
        for (Long appId : probeAppIds()) {
            tokenService.revokeAll(appId);
        }
        // meta_table 也必须清：上一个测试补的元数据会让"没元数据应报 FAIL"那条假通过
        exec("DELETE FROM meta_table WHERE dataset_id IN ('" + CODE_A + "','" + CODE_B + "','t8801_erp2')");
        exec("DELETE FROM open_app_log WHERE app_id IN (SELECT id FROM open_app WHERE tenant_id IN ("
                + TENANT_A + "," + TENANT_B + "))");
        exec("DELETE FROM open_app WHERE tenant_id IN (" + TENANT_A + "," + TENANT_B + ")");
        exec("DELETE FROM dataset WHERE code IN ('" + CODE_A + "','" + CODE_B + "','t8801_erp2')");
        exec("DELETE FROM datasource WHERE code IN ('" + DS_A + "','" + DS_B + "')");
        exec("DELETE FROM sys_tenant WHERE tenant_id IN (" + TENANT_A + "," + TENANT_B + ")");
    }

    // 创建与密钥

    @Test
    void createReturnsSecretOnceAndListNeverDoes() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        String secret = created.path("clientSecret").asText();
        assertTrue(secret.startsWith("sk_live_"), "创建响应里要有一次明文密钥");
        long appId = created.path("id").asLong();
        assertTrue(appId > 0);

        JsonNode list = data(mockMvc.perform(get(APPS).header(HEADER, TENANT_A)).andReturn());
        assertEquals(1, list.size());
        JsonNode row = list.get(0);
        assertFalse(row.has("clientSecret"), "列表绝不能带明文密钥");
        assertFalse(row.has("secretHash"), "哈希也没有展示价值，不该出去");
        assertEquals(secret.substring(0, 12), row.path("secretPrefix").asText(),
                "前缀必须是实际密钥的前缀，否则密钥管理页认领不上");
        assertEquals(CODE_A, row.path("datasetCode").asText());
        assertTrue(row.path("datasetActive").asBoolean());
    }

    @Test
    void resetSecretReturnsNewSecretAndInvalidatesOld() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        long appId = created.path("id").asLong();
        String oldSecret = created.path("clientSecret").asText();
        String clientId = created.path("clientId").asText();

        // 先用旧密钥换一张令牌
        String token = issueToken(clientId, oldSecret);

        JsonNode reset = data(mockMvc.perform(
                post(APPS + "/" + appId + "/secret").header(HEADER, TENANT_A)).andReturn());
        String newSecret = reset.path("clientSecret").asText();
        assertFalse(oldSecret.equals(newSecret), "重置必须是新密钥");
        assertEquals(clientId, reset.path("clientId").asText(), "client_id 不可变");

        // 旧令牌必须失效：旧密钥已不可用，而用它换出来的令牌还能调用，等于"重置了但没生效"
        assertTrue(tokenService.verify(token).isEmpty(), "重置密钥后旧令牌必须失效");

        // 旧密钥换不出新令牌
        MvcResult bad = mockMvc.perform(post("/openapi/v1/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials")
                .param("client_id", clientId)
                .param("client_secret", oldSecret)).andReturn();
        assertEquals(401, bad.getResponse().getStatus());
    }

    // 配额

    @Test
    void quotaRejectsWhenExhausted() throws Exception {
        // TENANT_A 的 open_app_quota = 2
        data(create(TENANT_A, "应用1"));
        data(create(TENANT_A, "应用2"));

        MvcResult third = create(TENANT_A, "应用3");
        assertEquals(409, third.getResponse().getStatus(), "配额用满要拒绝");
        JsonNode failure = json(third);
        // 数值在 error 里（QuotaCheckVO#hint 拼进 message），hint 是固定的行动建议。
        assertTrue(failure.path("error").asText().contains("配额"), failure.toString());
        assertTrue(failure.path("error").asText().contains("上限 2"),
                "error 要带上限值：" + failure.path("error").asText());
        assertFalse(failure.path("hint").asText().isBlank(), "hint 要告诉运维下一步做什么");
    }

    @Test
    void quotaZeroMeansNothingAllowedNotEmpty() throws Exception {
        // 这是 open_app_quota 与 max_datasets 的语义分界：0 = 不许建
        exec("UPDATE sys_tenant SET open_app_quota = 0 WHERE tenant_id = " + TENANT_B);
        MvcResult r = create(TENANT_B, "应用X");
        assertEquals(409, r.getResponse().getStatus(),
                "open_app_quota=0 必须是「一个都不能建」，不能当成「不限」");
    }

    @Test
    void quotaEndpointReportsUsage() throws Exception {
        data(create(TENANT_A, "应用1"));
        JsonNode quota = data(mockMvc.perform(get(APPS + "/quota").header(HEADER, TENANT_A)).andReturn());
        assertEquals(1, quota.path("used").asLong());
        assertEquals(2, quota.path("quota").asInt());
        assertFalse(quota.path("unlimited").asBoolean());
        assertEquals(1, quota.path("remaining").asLong());
    }

    @Test
    void disabledAppsStillCountTowardQuota() throws Exception {
        long appId = data(create(TENANT_A, "应用1")).path("id").asLong();
        data(create(TENANT_A, "应用2"));
        // 停用第一个：配额不该因此空出来（否则"停用→新建→再停用"可无限扩容）
        mockMvc.perform(put(APPS + "/" + appId + "/status").header(HEADER, TENANT_A)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"1\"}")).andReturn();
        assertEquals(409, create(TENANT_A, "应用3").getResponse().getStatus(),
                "停用不等于让出名额");
    }

    // 域变更

    @Test
    void changingDomainInvalidatesTokens() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        long appId = created.path("id").asLong();
        String token = issueToken(created.path("clientId").asText(),
                created.path("clientSecret").asText());
        assertTrue(tokenService.verify(token).isPresent());

        // TENANT_A 下再建一个域，然后改绑过去
        long dsA = queryLong("SELECT id FROM datasource WHERE code = '" + DS_A + "'");
        insertDataset("t8801_erp2", "探针A2", dsA, TENANT_A);
        try {
            mockMvc.perform(put(APPS + "/" + appId).header(HEADER, TENANT_A)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(saveBody("应用A", "t8801_erp2"))))
                    .andReturn();
            assertTrue(tokenService.verify(token).isEmpty(),
                    "改域必须清在途令牌：否则旧令牌还带着旧域继续查，接口全 200 但数据是别的域");
        } finally {
            exec("DELETE FROM dataset WHERE code = 't8801_erp2'");
        }
    }

    @Test
    void cannotBindDomainOfAnotherTenant() throws Exception {
        // CODE_B 属于 TENANT_B；TENANT_A 的应用绑它等于跨租户查数
        MvcResult r = create(TENANT_A, "应用A", CODE_B);
        assertEquals(400, r.getResponse().getStatus());
        assertTrue(json(r).path("error").asText().contains("不属于"), json(r).toString());
    }

    @Test
    void unknownScopeIsRejectedNotSilentlyDropped() throws Exception {
        Map<String, Object> body = saveBody("应用A", CODE_A);
        body.put("scopes", "ask:qury");
        MvcResult r = mockMvc.perform(post(APPS).header(HEADER, TENANT_A)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andReturn();
        assertEquals(400, r.getResponse().getStatus(),
                "拼错的 scope 若被静默丢掉，现象是「403 缺少 ask:qury」——对接方会去找一个不存在的权限");
        assertTrue(json(r).path("error").asText().contains("ask:qury"));
    }

    // 停用与删除

    @Test
    void disablingAppInvalidatesTokens() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        long appId = created.path("id").asLong();
        String token = issueToken(created.path("clientId").asText(),
                created.path("clientSecret").asText());

        mockMvc.perform(put(APPS + "/" + appId + "/status").header(HEADER, TENANT_A)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"1\"}")).andReturn();
        assertTrue(tokenService.verify(token).isEmpty(), "停用必须立即失效全部令牌");
    }

    @Test
    void deleteRequiresDisabledLongEnough() throws Exception {
        long appId = data(create(TENANT_A, "应用A")).path("id").asLong();
        // 刚建就删：前置条件不满足（要求先停用满 7 天）
        assertEquals(409, mockMvc.perform(delete(APPS + "/" + appId).header(HEADER, TENANT_A))
                .andReturn().getResponse().getStatus());

        // 停用但不满 7 天，仍然不行
        mockMvc.perform(put(APPS + "/" + appId + "/status").header(HEADER, TENANT_A)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"1\"}")).andReturn();
        assertEquals(409, mockMvc.perform(delete(APPS + "/" + appId).header(HEADER, TENANT_A))
                .andReturn().getResponse().getStatus());

        // 把 update_time 拨回 8 天前，模拟观察期满
        exec("UPDATE open_app SET update_time = now() - interval '8 days' WHERE id = " + appId);
        JsonNode deleted = data(mockMvc.perform(delete(APPS + "/" + appId).header(HEADER, TENANT_A))
                .andReturn());
        assertEquals(appId, deleted.path("id").asLong(), "删除要返回最后一份快照（前端判据是有 data 键）");

        // 删掉之后详情 404
        assertEquals(404, mockMvc.perform(get(APPS + "/" + appId).header(HEADER, TENANT_A))
                .andReturn().getResponse().getStatus());
    }

    // 平台视角与越权

    @Test
    void platformViewSeesAllTenants() throws Exception {
        long appA = data(create(TENANT_A, "应用A")).path("id").asLong();
        long appB = data(create(TENANT_B, "应用B")).path("id").asLong();

        // 不带 header = 平台视角
        JsonNode all = data(mockMvc.perform(get(APPS)).andReturn());
        assertTrue(all.size() >= 2, "平台视角要看得到两个租户的应用");
        JsonNode quota = data(mockMvc.perform(get(APPS + "/quota")).andReturn());
        assertTrue(quota.path("unlimited").asBoolean(), "平台视角没有配额概念");

        // 平台视角能看单个租户的应用
        assertEquals(appA, data(mockMvc.perform(get(APPS + "/" + appA)).andReturn())
                .path("id").asLong());
        assertEquals(appB, data(mockMvc.perform(get(APPS + "/" + appB)).andReturn())
                .path("id").asLong());
    }

    @Test
    void tenantViewCannotSeeOtherTenantApp() throws Exception {
        long appB = data(create(TENANT_B, "应用B")).path("id").asLong();

        // A 看 B 的应用：必须 404（403 会确认"这个 id 存在"，可枚举别人的应用）
        assertEquals(404, mockMvc.perform(get(APPS + "/" + appB).header(HEADER, TENANT_A))
                .andReturn().getResponse().getStatus());
        // A 的列表里没有 B 的应用
        JsonNode list = data(mockMvc.perform(get(APPS).header(HEADER, TENANT_A)).andReturn());
        for (JsonNode row : list) {
            assertEquals(TENANT_A, row.path("tenantId").asLong(), "租户只能看到自己的");
        }
        // A 不能重置 B 的密钥
        assertEquals(404, mockMvc.perform(post(APPS + "/" + appB + "/secret").header(HEADER, TENANT_A))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void tenantCannotCreateAppForAnotherTenant() throws Exception {
        Map<String, Object> body = saveBody("应用A", CODE_A);
        body.put("tenantId", TENANT_B);
        MvcResult r = mockMvc.perform(post(APPS).header(HEADER, TENANT_A)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andReturn();
        assertEquals(400, r.getResponse().getStatus(), "不能替其他租户新建");
    }

    @Test
    void platformCreateRequiresTenantId() throws Exception {
        Map<String, Object> body = saveBody("应用A", CODE_A);
        MvcResult r = mockMvc.perform(post(APPS)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andReturn();
        assertEquals(400, r.getResponse().getStatus(), "平台视角新建必须指定归属租户");
        assertTrue(json(r).path("error").asText().contains("tenantId"));
    }

    // 自检与审计

    @Test
    void selfTestFailsWhenDomainHasNoMetadata() throws Exception {
        // 探针域只有 dataset 行、没有 meta_table —— 自检必须报 FAIL 而不是放行： "接口能通但答案不可信"是最难发现的一种看起来正常
        long appId = data(create(TENANT_A, "应用A")).path("id").asLong();
        JsonNode result = data(mockMvc.perform(
                post(APPS + "/" + appId + "/selftest").header(HEADER, TENANT_A)).andReturn());
        assertFalse(result.path("ok").asBoolean(), "没元数据必须判不通过");
        boolean metaFailed = false;
        for (JsonNode step : result.path("steps")) {
            if ("元数据".equals(step.path("name").asText())) {
                metaFailed = "FAIL".equals(step.path("status").asText());
            }
        }
        assertTrue(metaFailed, "元数据这一项必须是 FAIL（不是 SKIP）");
    }

    @Test
    void selfTestPassesOnceDomainHasMetadata() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        long appId = created.path("id").asLong();
        String token = issueToken(created.path("clientId").asText(),
                created.path("clientSecret").asText());

        // 探针域补一张表，让"元数据"这一项通过
        insertMetaTable(CODE_A, TENANT_A, "t_order");
        try {
            JsonNode result = data(mockMvc.perform(
                    post(APPS + "/" + appId + "/selftest").header(HEADER, TENANT_A)).andReturn());
            assertTrue(result.path("ok").asBoolean(), result.toString());
            boolean hasTokenStep = false;
            for (JsonNode step : result.path("steps")) {
                assertFalse("FAIL".equals(step.path("status").asText()), "健康应用不该有 FAIL：" + step);
                if ("令牌往返".equals(step.path("name").asText())) {
                    hasTokenStep = true;
                }
            }
            assertTrue(hasTokenStep, "令牌往返必须真的跑一遍——前面几项都只是读库判断");
            // 自检自己签发的那张必须已经撤销，但用户已有的令牌不该被影响
            assertTrue(tokenService.verify(token).isPresent(),
                    "自检只吊销它自己签的那张，不能顺手清掉别人的令牌");
        } finally {
            // meta_table 的列是 dataset_id（存的就是数据集编码），不是 dataset_code
            exec("DELETE FROM meta_table WHERE dataset_id = '" + CODE_A + "'");
        }
    }

    @Test
    void changesRecordedAndNeverContainSecret() throws Exception {
        JsonNode created = data(create(TENANT_A, "应用A"));
        long appId = created.path("id").asLong();
        String secret = created.path("clientSecret").asText();
        mockMvc.perform(post(APPS + "/" + appId + "/secret").header(HEADER, TENANT_A)).andReturn();

        JsonNode changes = data(mockMvc.perform(
                get(APPS + "/" + appId + "/changes").header(HEADER, TENANT_A)).andReturn());
        assertTrue(changes.size() >= 2, "创建与重置都要留痕");

        String raw = changes.toString();
        assertFalse(raw.contains(secret), "审计里绝不能出现密钥明文");
        assertFalse(raw.contains("$2a$"), "也不能出现 bcrypt 哈希——审计表泄露等于密钥泄露");
        assertTrue(raw.contains("secretPrefix"), "只记前缀，用于「换过没有」的判断");
    }

    // 辅助

    /** 真正发请求并返回结果。 */
    private MvcResult create(long tenant, String name) throws Exception {
        return create(tenant, name, tenant == TENANT_A ? CODE_A : CODE_B);
    }

    private MvcResult create(long tenant, String name, String datasetCode) throws Exception {
        return mockMvc.perform(post(APPS).header(HEADER, tenant)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(saveBody(name, datasetCode)))).andReturn();
    }

    private Map<String, Object> saveBody(String name, String datasetCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("datasetCode", datasetCode);
        body.put("scopes", "ask:query ask:stream");
        body.put("qps", 5);
        return body;
    }

    private String issueToken(String clientId, String secret) throws Exception {
        MvcResult r = mockMvc.perform(post("/openapi/v1/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials")
                .param("client_id", clientId)
                .param("client_secret", secret)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json(r).path("access_token").asText();
    }

    private int countTokensOf(long appId) {
        return tokenService.revokeAll(appId);
    }

    private long insertDatasource(String code, long tenant) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO datasource (code, name, jdbc_url, username, password_enc, "
                             + "key_version, dialect, status, tenant_id) "
                             + "VALUES (?, ?, 'jdbc:postgresql://127.0.0.1:15432/nl2sql_ddd', 'u', "
                             + "'v1:probe', 1, 'postgresql', 'active', ?) RETURNING id")) {
            ps.setString(1, code);
            ps.setString(2, code);
            ps.setLong(3, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong(1);
            }
        }
    }

    private void insertDataset(String code, String name, long datasourceId, long tenant) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO dataset (code, name, datasource_id, status, tenant_id) "
                             + "VALUES (?, ?, ?, 'active', ?)")) {
            ps.setString(1, code);
            ps.setString(2, name);
            ps.setLong(3, datasourceId);
            ps.setLong(4, tenant);
            ps.executeUpdate();
        }
    }

    /** 给探针域补一张表，让自检的"元数据"一项通过。 */
    private void insertMetaTable(String datasetCode, long tenant, String tableName) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO meta_table (dataset_id, name, biz_name, aliases, ord, "
                             + "is_queryable, is_sensitive, reviewed, tenant_id) "
                             + "VALUES (?, ?, ?, '{}', 0, true, false, false, ?)")) {
            ps.setString(1, datasetCode);
            ps.setString(2, tableName);
            ps.setString(3, "订单");
            ps.setLong(4, tenant);
            ps.executeUpdate();
        }
    }

    private java.util.List<Long> probeAppIds() throws Exception {
        java.util.List<Long> ids = new java.util.ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id FROM open_app WHERE tenant_id IN (" + TENANT_A + "," + TENANT_B + ")")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }

    private long queryLong(String sql) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private void exec(String sql) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.executeUpdate();
        }
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode data(MvcResult r) throws Exception {
        JsonNode body = json(r);
        assertNotNull(body.get("data"), "期望有 data 键：" + body);
        return body.get("data");
    }
}
