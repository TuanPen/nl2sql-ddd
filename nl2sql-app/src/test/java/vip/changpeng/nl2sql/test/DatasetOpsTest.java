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
import org.springframework.test.web.servlet.MockMvc;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IIndexRebuildLockPort;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 数据集自检与索引重建（数据集索引运维）。 */
@SpringBootTest(properties = {
        "nl2sql.embedding.provider=hash",
        "nl2sql.llm.provider=scripted"
})
@AutoConfigureMockMvc
class DatasetOpsTest {

    private static final String PROBE_DATASET = "zzz_ops_probe";

    private static final long PROBE_TENANT = 996L;

    private static final long OTHER_TENANT = 999L;

    private static final String METRIC_CODE = "probe_amount";

    /** 1 张表 + 2 列 + 1 指标 = 4 块；关系为空 */
    private static final int EXPECTED_CHUNKS = 4;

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

    @Autowired
    private IIndexRebuildLockPort rebuildLockPort;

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
                    + " VALUES ('" + PROBE_DATASET + "', '运维探针', " + datasourceId
                    + ", 'active', " + PROBE_TENANT + ")");
            statement.executeUpdate("INSERT INTO meta_table (dataset_id, name, biz_name, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', '订单', " + PROBE_TENANT + ")");
            statement.executeUpdate("INSERT INTO meta_column"
                    + " (dataset_id, table_name, name, biz_name, data_type, role, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', 'amount', '金额', 'numeric', 'MEASURE', "
                    + PROBE_TENANT + ")");
            statement.executeUpdate("INSERT INTO meta_column"
                    + " (dataset_id, table_name, name, biz_name, data_type, role, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 't_order', 'created_at', '创建时间', 'timestamp', 'TIME', "
                    + PROBE_TENANT + ")");
            statement.executeUpdate("INSERT INTO meta_metric"
                    + " (dataset_id, code, biz_name, expr, requires, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', '" + METRIC_CODE + "', '金额', 'SUM(amount)',"
                    + " '{t_order}', " + PROBE_TENANT + ")");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("自检只读：跑完不产生任何索引块")
    void validateIsReadOnly() throws Exception {
        JsonNode data = validate(null);

        assertEquals(PROBE_DATASET, data.path("datasetCode").asText());
        assertEquals(0, data.path("errorCount").asInt(), "探针语义层是干净的，实际：" + data);
        assertEquals(0, chunkCountInDb(), "自检不能有副作用");
    }

    @Test
    @DisplayName("空表达式报 ERROR，且定位到具体指标")
    void validateReportsError() throws Exception {
        breakMetric();

        JsonNode data = validate(null);

        assertTrue(data.path("errorCount").asInt() >= 1, "空表达式必须算 ERROR，实际：" + data);
        assertFalse(data.path("clean").asBoolean());

        // 不能只看 issues[0]：同一条指标还会产出「缺口径」这类 WARN， 而其它过滤器（表名、列角色）也可能先追加自己的问题，顺序不是这里要断言的东西
        boolean located = false;
        for (JsonNode issue : data.path("issues")) {
            String severity = issue.path("severity").asText();
            assertTrue("error".equals(severity) || "warn".equals(severity),
                    "severity 要出编码而不是枚举名（ERROR/WARN），否则前端按 code 分支会全落到默认样式");
            if (("metric:" + METRIC_CODE).equals(issue.path("target").asText())
                    && "error".equals(severity)) {
                located = true;
            }
        }
        assertTrue(located, "问题里必须有一条 metric:" + METRIC_CODE + " 的 ERROR，实际：" + data);
    }

    @Test
    @DisplayName("重建写入全部块，并回显索引版本与维度")
    void reindexWritesWholeIndex() throws Exception {
        JsonNode data = reindex(null);

        assertTrue(data.path("indexed").asBoolean(), "自检干净时必须真的重建，实际：" + data);
        assertEquals(EXPECTED_CHUNKS, data.path("chunkCount").asInt());
        assertEquals("hash", data.path("indexVersion").asText(),
                "回显版本是召回能否用向量通道的唯一判据");
        assertEquals(1024, data.path("dimension").asInt(), "维度要与 schema_chunk.embedding 一致");
        assertEquals(EXPECTED_CHUNKS, chunkCountInDb());
    }

    @Test
    @DisplayName("重建是全量替换：删掉的对象不会留在索引里")
    void reindexReplacesInsteadOfAppending() throws Exception {
        reindex(null);
        execute("DELETE FROM meta_metric WHERE dataset_id = '" + PROBE_DATASET + "'");

        JsonNode again = reindex(null);

        assertEquals(EXPECTED_CHUNKS - 1, again.path("chunkCount").asInt(),
                "少了 1 个指标就该少 1 块；块数不变说明只是追加，已删除的指标还会被召回");
        assertEquals(EXPECTED_CHUNKS - 1, chunkCountInDb());
    }

    @Test
    @DisplayName("自检有 ERROR 时拒绝重建，索引原样保留")
    void reindexRefusesWhenSelfCheckFails() throws Exception {
        reindex(null);
        breakMetric();

        JsonNode data = reindex(null);

        assertFalse(data.path("indexed").asBoolean(), "带 ERROR 的语义层不该建索引");
        assertEquals(EXPECTED_CHUNKS, data.path("chunkCount").asInt(),
                "报的是现有块数，" + EXPECTED_CHUNKS + " 而不是 0——0 会被读成索引被清空了");
        assertEquals(EXPECTED_CHUNKS, chunkCountInDb(), "被拦下时不能动旧索引");
        assertTrue(data.path("note").asText().contains("未改动"));
    }

    @Test
    @DisplayName("同一数据集正在重建时，第二个请求立刻 409，不排队")
    void reindexIsBusyWhenLockHeld() throws Exception {
        Optional<IIndexRebuildLockPort.Handle> held = rebuildLockPort.tryAcquire(PROBE_DATASET);
        assertTrue(held.isPresent(), "锁本身要能拿到，否则这条用例测的是别的东西");
        try {
            JsonNode failure = reindexRaw(null);
            assertEquals("BUSY", failure.path("stage").asText(),
                    "并发重建必须立刻失败：排队等待会把一次几十秒的操作叠成两次");
        } finally {
            held.get().close();
        }

        assertTrue(reindex(null).path("indexed").asBoolean(), "锁释放后要能正常重建");
    }

    @Test
    @DisplayName("跨租户重建返回 404，与不存在同形")
    void crossTenantReindexIsRejected() throws Exception {
        JsonNode failure = reindexRaw(OTHER_TENANT);

        assertEquals("DATASET", failure.path("stage").asText());
        assertEquals(0, chunkCountInDb(), "被拒的请求不能留下任何块");
    }

    // 辅助

    private JsonNode validate(Long actingTenantId) throws Exception {
        var request = post("/api/admin/datasets/" + PROBE_DATASET + "/validate");
        if (actingTenantId != null) {
            request.header(HEADER, actingTenantId);
        }
        String raw = mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(raw).path("data");
    }

    private JsonNode reindex(Long actingTenantId) throws Exception {
        var request = post("/api/admin/datasets/" + PROBE_DATASET + "/reindex");
        if (actingTenantId != null) {
            request.header(HEADER, actingTenantId);
        }
        String raw = mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(raw).path("data");
    }

    /** 失败路径用：不预设状态码，把响应体原样交回去断言 */
    private JsonNode reindexRaw(Long actingTenantId) throws Exception {
        var request = post("/api/admin/datasets/" + PROBE_DATASET + "/reindex");
        if (actingTenantId != null) {
            request.header(HEADER, actingTenantId);
        }
        return objectMapper.readTree(mockMvc.perform(request).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    private void breakMetric() throws Exception {
        execute("UPDATE meta_metric SET expr = '' WHERE dataset_id = '" + PROBE_DATASET
                + "' AND code = '" + METRIC_CODE + "'");
    }

    private void execute(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private int chunkCountInDb() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT count(*) FROM schema_chunk WHERE dataset_id = '" + PROBE_DATASET + "'")) {
            rs.next();
            return rs.getInt(1);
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

    /** 清干净三类残留：块、元数据、数据集。 */
    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM schema_chunk WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_metric WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_table WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM dataset WHERE code = '" + PROBE_DATASET + "'");
        }
    }
}
