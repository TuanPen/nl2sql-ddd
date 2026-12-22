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

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 数据源试连（保存校验）。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class DatasourceProbeTest {

    private static final long PROBE_TENANT = 995L;

    private static final long OTHER_TENANT = 999L;

    private static final String DS_CODE = "zzz_probe_ds";

    private static final String HEADER = "X-Acting-Tenant";

    /** 测试自己连的那个库；账号密码与 application-local.yml 无关，用的是容器默认账号 */
    private static final String GOOD_URL = "jdbc:postgresql://127.0.0.1:15432/nl2sql_ddd";

    private static final String GOOD_USER = "postgres";

    private static final String GOOD_PASSWORD = "postgres";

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
    void cleanBefore() throws Exception {
        // 造一个超管会话：既有测试都在写"平台视角"的用例（原先靠不带 X-Acting-Tenant 取得）
        mockMvc = new AdminMockMvc(rawMvc);
        mockMvc.useToken(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort));

        deleteProbeRows();
    }

    @AfterEach
    void cleanAfter() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("请求体试连成功：能读出数据库产品与版本")
    void probeWithBodySucceeds() throws Exception {
        JsonNode data = probe(Map.of(
                "jdbcUrl", GOOD_URL,
                "username", GOOD_USER,
                "password", GOOD_PASSWORD));

        assertTrue(data.path("ok").asBoolean(), "这组参数应该连得上，实际：" + data);
        assertTrue(data.path("product").asText().contains("PostgreSQL"),
                "product 应含产品名，实际：" + data.path("product").asText());
        assertTrue(data.path("elapsedMillis").asLong() >= 0, "耗时必须有值");
    }

    @Test
    @DisplayName("密码错时是 200 + ok=false，且错误里不含明文密码")
    void wrongPasswordReturnsOkFalseWithoutLeaking() throws Exception {
        JsonNode data = probe(Map.of(
                "jdbcUrl", GOOD_URL,
                "username", GOOD_USER,
                "password", "definitely-not-the-password"));

        assertFalse(data.path("ok").asBoolean(), "密码错必须判失败，实际：" + data);
        String error = data.path("error").asText();
        assertFalse(error.isBlank(), "失败必须给出原因，否则运维只能猜");
        assertFalse(error.contains("definitely-not-the-password"),
                "错误消息里出现了明文密码，这段文字会被贴进工单：" + error);
    }

    @Test
    @DisplayName("已存配置试连：解密后能连上")
    void probeStoredDecryptsAndConnects() throws Exception {
        createDatasource();

        JsonNode data = readData(mockMvc.perform(post("/api/admin/datasources/" + DS_CODE + "/test")
                        .header(HEADER, PROBE_TENANT))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertTrue(data.path("ok").asBoolean(),
                "密文 → 解密 → 建连接 这条链路断了，实际：" + data);
    }

    @Test
    @DisplayName("试连不存在的编码是 404")
    void probeStoredUnknownCode() throws Exception {
        mockMvc.perform(post("/api/admin/datasources/zzz_not_exists/test").header(HEADER, PROBE_TENANT))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("跨租户试连是 404（不是 403：403 等于确认它存在）")
    void probeStoredCrossTenant() throws Exception {
        createDatasource();

        mockMvc.perform(post("/api/admin/datasources/" + DS_CODE + "/test").header(HEADER, OTHER_TENANT))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("URL 里拼 password 参数直接 400")
    void probeRejectsPasswordInUrl() throws Exception {
        mockMvc.perform(post("/api/admin/datasources/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jdbcUrl", GOOD_URL + "?password=oops",
                                "username", GOOD_USER,
                                "password", GOOD_PASSWORD))))
                .andExpect(status().isBadRequest());
    }

    private JsonNode probe(Map<String, Object> body) throws Exception {
        return readData(mockMvc.perform(post("/api/admin/datasources/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void createDatasource() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", DS_CODE);
        body.put("name", "试连探针数据源");
        body.put("jdbcUrl", GOOD_URL);
        body.put("username", GOOD_USER);
        body.put("password", GOOD_PASSWORD);
        body.put("tenantId", PROBE_TENANT);
        mockMvc.perform(post("/api/admin/datasources")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private JsonNode readData(String raw) throws Exception {
        JsonNode root = objectMapper.readTree(raw);
        assertEquals(200, root.path("code").asInt(), "接口没返回成功：" + raw);
        JsonNode data = root.path("data");
        assertNotNull(data, "缺 data 键：" + raw);
        return data;
    }

    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM dataset WHERE code LIKE 'zzz_probe_%'");
            statement.executeUpdate("DELETE FROM datasource WHERE code = '" + DS_CODE + "'");
        }
    }
}
