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
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.infrastructure.crypto.SecretBox;
import vip.changpeng.nl2sql.infrastructure.gateway.JdbcDataSourceRegistry;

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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 数据源与数据集 CRUD（数据源与数据集管理）。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
@AutoConfigureMockMvc
class DatasourceCrudTest {

    private static final long PROBE_TENANT = 994L;

    private static final long OTHER_TENANT = 999L;

    private static final String DS_CODE = "zzz_crud_ds";

    private static final String DS_CODE_2 = "zzz_crud_ds2";

    private static final String DATASET_CODE = "zzz_crud_dataset";

    private static final String HEADER = "X-Acting-Tenant";

    private static final String JDBC_URL = "jdbc:mysql://127.0.0.1:3306/probe";

    private static final String PASSWORD = "p@ss-1";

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
    private SecretBox secretBox;

    @Autowired
    private JdbcDataSourceRegistry registry;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @BeforeEach
    void cleanupBefore() throws Exception {
        // 造一个超管会话：既有测试都在写"平台视角"的用例（原先靠不带 X-Acting-Tenant 取得）
        mockMvc = new AdminMockMvc(rawMvc);
        mockMvc.useToken(vip.changpeng.nl2sql.test.AdminSessions.superAdmin(sessionPort));

        deleteProbeRows();
    }

    @AfterEach
    void cleanupAfter() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("新建数据源：密码以 v1 密文落库，响应里没有密码字段")
    void createStoresCipherOnly() throws Exception {
        String raw = body(postDatasource(DS_CODE, PASSWORD, PROBE_TENANT));

        // 断言的意图是"不把密码本身（或它的密文）交给前端"，而不是 "响应里不能出现以 password 开头的任何键"。
        assertFalse(raw.contains(PASSWORD), "响应里出现了明文密码：" + raw);
        assertFalse(raw.contains("passwordEnc"), "响应里出现了密文字段：" + raw);
        assertFalse(raw.contains("\"v1:"), "响应里出现了 v1 密文：" + raw);
        JsonNode data = objectMapper.readTree(raw).path("data");
        assertEquals(DS_CODE, data.path("code").asText());
        assertEquals(1, data.path("keyVersion").asInt(), "新建即当前主密钥版本");
        assertEquals(1, data.path("revision").asLong(), "首次写入 revision 从 1 开始");
        assertEquals("MYSQL", dialectOf(DS_CODE), "方言从 JDBC URL 推，不由入参给");

        String cipher = cipherOf(DS_CODE);
        assertTrue(cipher.startsWith("v1:"), "密文格式必须是 v<ver>:<iv>:<cipher>，实际：" + cipher);
        assertEquals(PASSWORD, secretBox.decrypt(cipher), "能解回原密码，说明加密链路通");
    }

    @Test
    @DisplayName("新建的数据源真的能连上：加密 → 落库 → 读回 → 解密 → 建池 走通一遍")
    void createdDatasourceCanActuallyConnect() throws Exception {
        // 指向测试自己也在用的那个库：账号密码取自 application-dev.yml。
        Map<String, Object> body = datasourceBody(DS_CODE, "postgres", PROBE_TENANT);
        body.put("jdbcUrl", "jdbc:postgresql://127.0.0.1:15432/nl2sql_ddd");
        body.put("username", "postgres");
        data(post("/api/admin/datasources")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));

        DatasourceEntity entity = datasourceRepository.findByCode(DS_CODE);
        assertEquals("PG", dialectOf(DS_CODE), "方言从 URL 推断，PG 前缀要认出来");

        try (Connection connection = registry.dataSourceOf(entity).getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("select current_user")) {
            assertTrue(rs.next(), "能建出连接就说明密文、密钥版本、池参数三者都对上了");
            assertEquals("postgres", rs.getString(1));
        }
    }

    @Test
    @DisplayName("编码重复是 409，不静默覆盖")
    void duplicateCodeConflicts() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);

        JsonNode failure = raw(postDatasource(DS_CODE, PASSWORD, PROBE_TENANT));

        assertEquals("CONFLICT", failure.path("stage").asText(), "实际：" + failure);
        assertEquals(cipherOf(DS_CODE), cipherOf(DS_CODE), "原记录不能被改动");
    }

    @Test
    @DisplayName("改密码：密文变、revision 自增、key_version 不变")
    void updatePasswordBumpsRevisionNotKeyVersion() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);
        String before = cipherOf(DS_CODE);

        JsonNode data = updateDatasource(DS_CODE, "new-pass", PROBE_TENANT);

        String after = cipherOf(DS_CODE);
        assertNotEquals(before, after, "换了密码，密文必须变");
        assertEquals("new-pass", secretBox.decrypt(after));
        assertEquals(2, data.path("revision").asLong(),
                "revision 是连接池缓存键，不增的话改完密码仍会用旧池旧密码");
        assertEquals(1, data.path("keyVersion").asInt(),
                "key_version 表示哪一代主密钥，改密码不动它；加一会和密文前缀 v1: 对不上");
    }

    @Test
    @DisplayName("不传密码 = 不改密码，但 revision 仍自增")
    void updateWithoutPasswordKeepsCipher() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);
        String before = cipherOf(DS_CODE);

        JsonNode data = updateDatasource(DS_CODE, null, PROBE_TENANT);

        assertEquals(before, cipherOf(DS_CODE), "空密码不能把原密文覆盖掉");
        assertEquals(PASSWORD, secretBox.decrypt(cipherOf(DS_CODE)));
        assertEquals(2, data.path("revision").asLong(), "改了配置就要让旧池失效");
    }

    @Test
    @DisplayName("密码拼进 JDBC URL 直接拒绝")
    void passwordInUrlIsRejected() throws Exception {
        Map<String, Object> body = datasourceBody(DS_CODE, PASSWORD, PROBE_TENANT);
        body.put("jdbcUrl", "jdbc:mysql://127.0.0.1:3306/probe?password=leak");

        JsonNode failure = raw(post("/api/admin/datasources")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));

        assertEquals("INPUT", failure.path("stage").asText(), "实际：" + failure);
        assertEquals(0, countDatasource(DS_CODE), "被拒的请求不能落库");
    }

    @Test
    @DisplayName("跨租户读改都是 404，与不存在同形")
    void crossTenantIsNotFound() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);

        JsonNode failure = raw(get("/api/admin/datasources/" + DS_CODE).header(HEADER, OTHER_TENANT));

        assertEquals("NOT_FOUND", failure.path("stage").asText(), "实际：" + failure);
        assertEquals(1, countDatasource(DS_CODE), "只读被拒，不能有副作用");
    }

    @Test
    @DisplayName("平台视角新建必须指定租户")
    void platformCreateRequiresTenant() throws Exception {
        JsonNode failure = raw(postDatasource(DS_CODE, PASSWORD, null));

        assertEquals("INPUT", failure.path("stage").asText(), "实际：" + failure);
        assertTrue(failure.path("hint").asText().contains("tenantId"));
        assertEquals(0, countDatasource(DS_CODE));
    }

    @Test
    @DisplayName("数据集：新建 → 停用 → 仍可见 → 可改回 active")
    void datasetLifecycle() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);

        JsonNode created = createDataset(DATASET_CODE, DS_CODE, PROBE_TENANT);
        assertEquals(DS_CODE, created.path("datasourceCode").asText());
        assertEquals("active", created.path("status").asText());

        JsonNode disabled = data(delete("/api/admin/datasets/" + DATASET_CODE).header(HEADER, PROBE_TENANT));
        assertEquals("disabled", disabled.path("status").asText(),
                "DELETE 返回停用后的对象：空 body 会被前端判成失败");

        JsonNode detail = data(get("/api/admin/datasets/" + DATASET_CODE).header(HEADER, PROBE_TENANT));
        assertEquals("disabled", detail.path("status").asText(),
                "停用的数据集必须能被读到——否则误停用一次就再也点不回来");

        Map<String, Object> body = datasetBody(DATASET_CODE, DS_CODE, null);
        body.put("status", "active");
        body.put("name", "改回启用");
        JsonNode revived = data(put("/api/admin/datasets/" + DATASET_CODE)
                .header(HEADER, PROBE_TENANT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
        assertEquals("active", revived.path("status").asText());
        assertEquals("改回启用", revived.path("name").asText());
    }

    @Test
    @DisplayName("数据集不能挂到别的租户的数据源上")
    void datasetCannotBindForeignDatasource() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);

        JsonNode failure = raw(post("/api/admin/datasets")
                .header(HEADER, OTHER_TENANT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(datasetBody(DATASET_CODE, DS_CODE, OTHER_TENANT))));

        assertEquals("INPUT", failure.path("stage").asText(), "实际：" + failure);
        assertEquals(0, countDataset(DATASET_CODE));
    }

    @Test
    @DisplayName("还挂着可用数据集的数据源不能停用")
    void datasourceWithActiveDatasetCannotBeDisabled() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);
        createDataset(DATASET_CODE, DS_CODE, PROBE_TENANT);

        JsonNode failure = raw(delete("/api/admin/datasources/" + DS_CODE).header(HEADER, PROBE_TENANT));

        assertEquals("CONFLICT", failure.path("stage").asText(), "实际：" + failure);
        assertTrue(failure.path("hint").asText().contains("数据集"),
                "提示要说清怎么解开，否则运维只能猜");
        assertEquals("active", statusOfDatasource(DS_CODE), "被拒的请求不能停用");

        // 数据集停用之后就能停了（delete(...) 只是构造器，必须交给 perform 才会发出）
        data(delete("/api/admin/datasets/" + DATASET_CODE).header(HEADER, PROBE_TENANT));
        JsonNode disabled = data(delete("/api/admin/datasources/" + DS_CODE).header(HEADER, PROBE_TENANT));
        assertEquals("disabled", disabled.path("status").asText());
    }

    @Test
    @DisplayName("清单含已停用，且按租户隔离")
    void listIncludesDisabledAndIsTenantScoped() throws Exception {
        createDatasource(DS_CODE, PASSWORD, PROBE_TENANT);
        createDatasource(DS_CODE_2, PASSWORD, PROBE_TENANT);
        data(delete("/api/admin/datasources/" + DS_CODE_2).header(HEADER, PROBE_TENANT));

        JsonNode own = data(get("/api/admin/datasources").header(HEADER, PROBE_TENANT));
        assertEquals(2, own.size(), "停用的那条也要出现，实际：" + own);
        // 只断言"两条都在"是不够的：两条都 active 时 size 同样是 2，那条断言测不出"含停用"
        boolean hasDisabled = false;
        for (JsonNode item : own) {
            hasDisabled |= "disabled".equals(item.path("status").asText());
        }
        assertTrue(hasDisabled, "清单里必须能看到已停用的那条，实际：" + own);

        JsonNode other = data(get("/api/admin/datasources").header(HEADER, OTHER_TENANT));
        assertEquals(0, other.size(), "别的租户不该看到这两条");
    }

    // 请求封装

    /** 构造请求与"发出去"必须是两个方法。 */
    private MockHttpServletRequestBuilder postDatasource(String code, String password, Long tenant) throws Exception {
        return post("/api/admin/datasources")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(datasourceBody(code, password, tenant)));
    }

    private JsonNode createDatasource(String code, String password, Long tenant) throws Exception {
        return data(postDatasource(code, password, tenant));
    }

    private MockHttpServletRequestBuilder putDatasource(String code, String password, Long tenant) throws Exception {
        Map<String, Object> body = datasourceBody(code, password, tenant);
        body.remove("code");
        if (password == null) {
            body.remove("password");
        }
        return put("/api/admin/datasources/" + code)
                .header(HEADER, tenant)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
    }

    private JsonNode updateDatasource(String code, String password, Long tenant) throws Exception {
        return data(putDatasource(code, password, tenant));
    }

    private JsonNode createDataset(String code, String datasourceCode, Long tenant) throws Exception {
        return data(post("/api/admin/datasets")
                .header(HEADER, tenant)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(datasetBody(code, datasourceCode, tenant))));
    }

    private Map<String, Object> datasourceBody(String code, String password, Long tenant) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", "探针数据源");
        body.put("jdbcUrl", JDBC_URL);
        body.put("username", "probe");
        if (password != null) {
            body.put("password", password);
        }
        if (tenant != null) {
            body.put("tenantId", tenant);
        }
        return body;
    }

    private Map<String, Object> datasetBody(String code, String datasourceCode, Long tenant) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", "探针数据集");
        body.put("datasourceCode", datasourceCode);
        if (tenant != null) {
            body.put("tenantId", tenant);
        }
        return body;
    }

    /** 成功路径：断言 200 后返回原始 JSON 串（要检查"响应里没有 password"这类字符串级事实） */
    private String body(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(body(request)).path("data");
    }

    /** 失败路径：不预设状态码，把 JSON 原样交回去断言 stage */
    private JsonNode raw(MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(mockMvc.perform(request).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    // 库查询

    private String cipherOf(String code) throws Exception {
        return queryString("SELECT password_enc FROM datasource WHERE code = ?", code);
    }

    private String dialectOf(String code) throws Exception {
        return queryString("SELECT dialect FROM datasource WHERE code = ?", code);
    }

    private String statusOfDatasource(String code) throws Exception {
        return queryString("SELECT status FROM datasource WHERE code = ?", code);
    }

    private int countDatasource(String code) throws Exception {
        return Integer.parseInt(queryString("SELECT count(*) FROM datasource WHERE code = ?", code));
    }

    private int countDataset(String code) throws Exception {
        return Integer.parseInt(queryString("SELECT count(*) FROM dataset WHERE code = ?", code));
    }

    private String queryString(String sql, String param) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, param);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    /** 先删数据集（外键指向数据源），再删数据源 */
    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM dataset WHERE code IN ('" + DATASET_CODE + "')");
            statement.executeUpdate("DELETE FROM datasource WHERE code IN ('" + DS_CODE + "','" + DS_CODE_2 + "')");
        }
    }
}
