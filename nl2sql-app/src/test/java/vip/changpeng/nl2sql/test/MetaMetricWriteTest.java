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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaCommandRepository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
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

/** 管理台指标接口（语义层写路径）：保存、自检回滚、越权、软删。 */
@SpringBootTest
@AutoConfigureMockMvc
class MetaMetricWriteTest {

    private static final String PROBE_DATASET = "zzz_metric_admin_probe";

    private static final long PROBE_TENANT = 998L;

    /** 与数据集归属不同的租户，用来验越权 */
    private static final long OTHER_TENANT = 999L;

    private static final String BASE = "/api/admin/meta/metrics";

    private static final String METRIC_CODE = "probe_metric";

    private static final String HEADER_ACTING_TENANT = "X-Acting-Tenant";

    @Autowired
    private MockMvc rawMvc;

    /** 接入登录鉴权之后 /api/admin/ 需要登录会话。 */
    private AdminMockMvc mockMvc;

    @Autowired
    private vip.changpeng.nl2sql.domain.identity.adapter.port.ISessionPort sessionPort;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IMetaCommandRepository commandRepository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
                    + " VALUES ('" + PROBE_DATASET + "', '探针数据集', " + datasourceId
                    + ", 'active', " + PROBE_TENANT + ")");
            // 探针表不是摆设：MetricDefinitionFilter 会检查 requires 里的表在快照里存不存在、 default_time_col 是不是 TIME 角色。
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
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("新增后列表能回显：表达式、依赖表、口径逐项对上")
    void createThenListShowsEveryField() throws Exception {
        JsonNode created = postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        assertTrue(created.path("data").path("saved").asBoolean(), "自检没通过，不该出现在这条用例里");
        assertEquals(METRIC_CODE, created.path("data").path("code").asText());

        JsonNode list = read("data", mockMvc.perform(get(BASE).param("datasetCode", PROBE_DATASET))
                .andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));

        assertEquals(1, list.size());
        assertEquals("SUM(amount)", list.get(0).path("expr").asText());
        assertEquals("t_order", list.get(0).path("requires").get(0).asText());
        assertEquals("不含退款", list.get(0).path("caliberDesc").asText());
        assertEquals(7, list.get(0).path("priority").asInt());
    }

    @Test
    @DisplayName("更新改的是内容，语义指纹跟着变")
    void updateChangesContentAndDigest() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));
        String before = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

        JsonNode data = putMetric(metricBody("SUM(pay_amount)", List.of("t_order"), "不含退款"), null)
                .path("data");
        assertTrue(data.path("saved").asBoolean(), "这条改动只换了表达式，不该被自检拦下");
        String after = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

        assertNotEquals(before, after,
                "走管理台改完元数据指纹不变 → 计划缓存永不失效 → 用户看到的还是旧口径");
        assertEquals("SUM(pay_amount)",
                metaRepository.load(PROBE_DATASET, PROBE_TENANT).findMetric(METRIC_CODE).orElseThrow().getExpr());
    }

    @Test
    @DisplayName("自检报 ERROR：返回 saved=false，且库里那一行一个字都没动")
    void errorIssueRollsBackAndKeepsOldValue() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        JsonNode result = putMetric(metricBody("SUM(amount)", List.of("no_such_table"), "不含退款"), null);
        JsonNode data = result.path("data");

        assertFalse(data.path("saved").asBoolean(), "依赖了一张不存在的表却保存成功");
        assertEquals(200, result.path("code").asInt(), "自检没过是业务结论，不是 HTTP 失败");
        assertTrue(hasErrorIssue(data), "issues 里没有 error 级问题，前端没法告诉操作者改哪里");

        MetaMetricEntity reloaded = metaRepository.load(PROBE_DATASET, PROBE_TENANT)
                .findMetric(METRIC_CODE).orElseThrow();
        assertEquals(List.of("t_order"), reloaded.getRequires(),
                "回滚没生效：库里已经是那张不存在的表，而接口说没保存");
    }

    @Test
    @DisplayName("表达式留空走自检链报 ERROR，而不是撞库的非空约束变成 500")
    void blankExprReportsIssueInsteadOfCrash() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        JsonNode result = putMetric(metricBody("", List.of("t_order"), "不含退款"), null);

        assertEquals(200, result.path("code").asInt(),
                "空表达式撞了 meta_metric.expr 的 NOT NULL，说明映射层把它转成了 null——"
                        + "现象是 500 + 约束名，而「缺少聚合表达式」那条 ERROR 永远走不到");
        assertFalse(result.path("data").path("saved").asBoolean());
        assertTrue(hasErrorIssue(result.path("data")));
    }

    @Test
    @DisplayName("跨租户写：404，且库里不变")
    void crossTenantWriteIsRejected() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        Map<String, Object> body = metricBody("SUM(1)", List.of("t_order"), "越权改的");
        String raw = mockMvc.perform(put(BASE + "/" + METRIC_CODE)
                        .param("datasetCode", PROBE_DATASET)
                        .header(HEADER_ACTING_TENANT, OTHER_TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        JsonNode failure = objectMapper.readTree(raw);
        assertEquals("DATASET", failure.path("stage").asText(),
                "越权必须回报「数据集不存在」——403 等于确认这个数据集存在，可以拿状态码差异枚举别人的编码");
        assertEquals("SUM(amount)",
                metaRepository.load(PROBE_DATASET, PROBE_TENANT).findMetric(METRIC_CODE).orElseThrow().getExpr());
    }

    @Test
    @DisplayName("只有 WARN 时放行：存下去，问题原样带回")
    void warnOnlySaveSucceeds() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        Map<String, Object> body = metricBody("SUM(amount)", List.of(), null);
        // 依赖表清空的同时必须把默认时间列也清掉：时间列要在依赖表里找， 依赖表为空时 filter 会判它"不存在或角色不是 TIME"，那是 ERROR，这条用例就测不到 WARN 分支了
        body.put("defaultTimeCol", null);
        JsonNode result = putMetric(body, null);
        JsonNode data = result.path("data");

        assertTrue(data.path("saved").asBoolean(),
                "只是缺依赖声明与口径（WARN）就拦住保存，操作者会被别人的历史问题挡在门外，且无处可改");
        assertFalse(hasErrorIssue(data));
        assertTrue(data.path("issues").size() > 0, "WARN 也要回传，否则缺口径的指标会一条条攒下去");
    }

    @Test
    @DisplayName("归档后列表不再返回；再归档一次是 404 而不是 200")
    void archiveHidesMetricAndSecondArchiveIs404() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        mockMvc.perform(delete(BASE + "/" + METRIC_CODE).param("datasetCode", PROBE_DATASET))
                .andExpect(status().isOk());

        JsonNode list = read("data", mockMvc.perform(get(BASE).param("datasetCode", PROBE_DATASET))
                .andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
        assertEquals(0, list.size(), "已归档的指标还在列表里，管理台会让人以为它仍在生效");

        mockMvc.perform(delete(BASE + "/" + METRIC_CODE).param("datasetCode", PROBE_DATASET))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("编码重复是 409，不是覆盖")
    void duplicateCodeReturnsConflict() throws Exception {
        postMetric(metricBody("SUM(amount)", List.of("t_order"), "不含退款"));

        String raw = mockMvc.perform(post(BASE)
                        .param("datasetCode", PROBE_DATASET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                metricBody("SUM(1)", List.of("t_order"), "第二次建同一个编码"))))
                .andExpect(status().isConflict())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertEquals("CONFLICT", objectMapper.readTree(raw).path("stage").asText());
        assertEquals("SUM(amount)",
                metaRepository.load(PROBE_DATASET, PROBE_TENANT).findMetric(METRIC_CODE).orElseThrow().getExpr(),
                "重复创建把已有指标覆盖了——这正是「不做 upsert」要防的事");
    }

    @Test
    @DisplayName("缺 datasetCode 是 400，不是 500")
    void missingDatasetCodeReturns400() throws Exception {
        String raw = mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                metricBody("SUM(1)", List.of(), null))))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertEquals("INPUT", objectMapper.readTree(raw).path("stage").asText());
    }

    @Test
    @DisplayName("事务内能读到自己刚写的行；回滚后读不到")
    void writeIsVisibleInsideTransactionAndGoneAfterRollback() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        MetaMetricEntity metric = MetaMetricEntity.builder()
                .code("tx_probe").bizName("事务探针").expr("SUM(1)").build();

        template.executeWithoutResult(status -> {
            commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric);
            assertEquals(1, metaRepository.load(PROBE_DATASET, PROBE_TENANT).getMetrics().size(),
                    "事务内读不到自己刚写的行 → 「写行 → 重载 → 自检」校验的永远是旧快照，ERROR 一条都报不出来");
            status.setRollbackOnly();
        });

        assertEquals(0, metaRepository.load(PROBE_DATASET, PROBE_TENANT).getMetrics().size(),
                "回滚后仍能读到，说明写与读不在同一个事务里");
    }

    // 请求与探针数据

    private Map<String, Object> metricBody(String expr, List<String> requires, String caliberDesc) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", METRIC_CODE);
        body.put("bizName", "探针销售额");
        body.put("expr", expr);
        body.put("requires", requires);
        body.put("aliases", List.of("探针销售额"));
        body.put("caliberDesc", caliberDesc);
        body.put("baseFilter", "status = 1");
        body.put("unit", "元");
        body.put("description", "探针用指标");
        body.put("defaultTimeCol", "created_at");
        body.put("priority", 7);
        return body;
    }

    private JsonNode postMetric(Map<String, Object> body) throws Exception {
        String raw = mockMvc.perform(post(BASE)
                        .param("datasetCode", PROBE_DATASET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode node = objectMapper.readTree(raw);
        assertEquals(200, node.path("code").asInt(), "成功响应必须是 AjaxResult 信封：" + raw);
        return node;
    }

    private JsonNode putMetric(Map<String, Object> body, Long actingTenantId) throws Exception {
        MockHttpServletRequestBuilder request = put(BASE + "/" + METRIC_CODE)
                .param("datasetCode", PROBE_DATASET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (actingTenantId != null) {
            request.header(HEADER_ACTING_TENANT, actingTenantId);
        }
        String raw = mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(raw);
    }

    private JsonNode read(String field, String raw) throws Exception {
        return objectMapper.readTree(raw).path(field);
    }

    private boolean hasErrorIssue(JsonNode data) {
        for (JsonNode issue : data.path("issues")) {
            if ("error".equals(issue.path("severity").asText())) {
                return true;
            }
        }
        return false;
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

    @Test
    @DisplayName("保存只回本对象的问题：别人的 WARN 只报总数")
    void issuesAreScopedToThisMetric() throws Exception {
        // 两条都先用写仓储落库（PUT 是更新语义，不存在会 404）。
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, probeMetric(METRIC_CODE, "探针销售额"));
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT,
                probeMetric("probe_metric_other", "别人的指标"));

        JsonNode data = putMetric(metricBody("SUM(amount)", List.of("t_order"), null), null)
                .path("data");

        assertTrue(data.path("saved").asBoolean(), "只有 WARN 必须放行：" + data);
        JsonNode issues = data.path("issues");
        assertTrue(issues.size() >= 1, "本指标自己的 WARN 必须返回，实际：" + issues);
        for (JsonNode issue : issues) {
            assertEquals("metric:" + METRIC_CODE, issue.path("target").asText(),
                    "返回了与本次改动无关的问题：" + issue);
        }
        assertTrue(data.path("otherWarnCount").asInt() >= 1,
                "另一个指标的 WARN 应只计入 otherWarnCount，实际：" + data);
    }

    private MetaMetricEntity probeMetric(String code, String bizName) {
        return MetaMetricEntity.builder()
                .code(code)
                .bizName(bizName)
                .expr("SUM(amount)")
                .requires(List.of("t_order"))
                .aliases(List.of())
                .caliber(MetricCaliberVO.of(null, null))
                .priority(1)
                .build();
    }

    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM meta_metric WHERE dataset_id = '" + PROBE_DATASET + "'");
            // 列挂在表上有 ON DELETE CASCADE，删表即删列
            statement.executeUpdate("DELETE FROM meta_table WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM dataset WHERE code = '" + PROBE_DATASET + "'");
        }
    }
}
