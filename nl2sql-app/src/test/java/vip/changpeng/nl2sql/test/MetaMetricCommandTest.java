package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaCommandRepository;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语义层写路径（语义层写路径）：插入、更新、软删，以及它们在读侧的表现。 */
@SpringBootTest
class MetaMetricCommandTest {

    /** 写路径探针专用数据集，用完即删，不影响任何真实数据集 */
    private static final String PROBE_DATASET = "zzz_metric_cmd_probe";

    private static final long PROBE_TENANT = 998L;

    private static final String METRIC_CODE = "probe_order_amount";

    private static final List<String> REQUIRES = List.of("t_order", "t_order_item");

    private static final List<String> ALIASES = List.of("探针销售额", "probe amount");

    @Autowired
    private IMetaCommandRepository commandRepository;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanup() throws Exception {
        deleteProbeRows();
    }

    @Test
    @DisplayName("插入后能读回：数组、口径、优先级、审核状态逐项往返")
    void insertThenLoadSeesEveryField() {
        assertEquals(1, commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额")));

        SemanticModelAggregate model = metaRepository.load(PROBE_DATASET, PROBE_TENANT);
        assertEquals(1, model.getMetrics().size(), "写进去的指标没被读出来");

        MetaMetricEntity loaded = model.findMetric(METRIC_CODE).orElseThrow();
        assertEquals("探针销售额", loaded.getBizName());
        assertEquals("SUM(amount)", loaded.getExpr());
        assertEquals(REQUIRES, loaded.getRequires(), "依赖表往返丢了——召回范围会悄悄变小");
        assertEquals(ALIASES, loaded.getAliases(), "别名往返丢了——用户换个说法就问不中");
        assertEquals("不含退款，仅统计已支付", loaded.getCaliber().getCaliberDesc());
        assertEquals("status = 1", loaded.getCaliber().getBaseFilter(), "口径 SQL 片段丢了，编译时不会拼这个过滤");
        assertEquals("元", loaded.getUnit());
        assertEquals(7, loaded.priorityOrZero());
        assertTrue(loaded.getReviewStatus().isConfirmed());
    }

    @Test
    @DisplayName("更新改的是内容，语义指纹随之变化")
    void updateChangesContentAndDigest() {
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额"));
        String before = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

        assertEquals(1, commandRepository.updateMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额（新口径）")));
        String after = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

        assertEquals("探针销售额（新口径）",
                metaRepository.load(PROBE_DATASET, PROBE_TENANT).findMetric(METRIC_CODE).orElseThrow().getBizName());
        assertNotEquals(before, after,
                "走业务写路径改完元数据指纹不变，等于计划缓存永不失效——现象是「改了口径，答案还是老口径」");
    }

    @Test
    @DisplayName("归档后不再进快照，但指纹会变（缓存该失效）")
    void archiveHidesMetricFromSnapshot() {
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额"));
        String before = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

        assertEquals(1, commandRepository.archiveMetric(PROBE_DATASET, PROBE_TENANT, METRIC_CODE));

        assertEquals(0, metaRepository.load(PROBE_DATASET, PROBE_TENANT).getMetrics().size(),
                "已归档的指标还出现在语义模型里，prompt 会继续把它教给模型");
        assertNotEquals(before, metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT),
                "归档等同于口径下线，缓存必须失效");
    }

    @Test
    @DisplayName("归档是幂等的：第二次返回 0，而不是报错")
    void archiveTwiceReturnsZero() {
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额"));

        assertEquals(1, commandRepository.archiveMetric(PROBE_DATASET, PROBE_TENANT, METRIC_CODE));
        assertEquals(0, commandRepository.archiveMetric(PROBE_DATASET, PROBE_TENANT, METRIC_CODE),
                "重复归档返回非 0，说明 WHERE 里的 NOT archived 没生效");
    }

    @Test
    @DisplayName("已归档的指标改不动：返回 0 且内容不变")
    void updateArchivedMetricIsRejected() {
        commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("探针销售额"));
        commandRepository.archiveMetric(PROBE_DATASET, PROBE_TENANT, METRIC_CODE);

        assertEquals(0, commandRepository.updateMetric(PROBE_DATASET, PROBE_TENANT, metric("偷偷改活")),
                "归档行能被更新，等于它在快照外被改了内容——谁取消归档就会冒出一条没人记得的指标");
        assertTrue(metaRepository.load(PROBE_DATASET, PROBE_TENANT).getMetrics().isEmpty());
    }

    @Test
    @DisplayName("调用方事务回滚时，写进去的行不留痕")
    void rollbackLeavesNoRow() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> template.execute(status -> {
            commandRepository.insertMetric(PROBE_DATASET, PROBE_TENANT, metric("会被回滚的指标"));
            throw new IllegalStateException("模拟自检不通过");
        }));

        assertEquals(0, metaRepository.load(PROBE_DATASET, PROBE_TENANT).getMetrics().size(),
                "回滚没生效：「写入 → 重载 → 自检 → 失败回滚」就是建立在这一点上");
    }

    @Test
    @DisplayName("归档列与表：已归档的列不进快照，未归档的照常进")
    void archivedColumnIsFilteredOut() throws Exception {
        insertProbeTable();
        insertProbeColumn("amount", false);
        insertProbeColumn("legacy_amount", true);

        SemanticModelAggregate model = metaRepository.load(PROBE_DATASET, PROBE_TENANT);
        List<String> columnNames = model.findTable("probe_table").orElseThrow().getColumns().stream()
                .map(column -> column.getName())
                .toList();

        assertEquals(List.of("amount"), columnNames,
                "已归档的列还在快照里，prompt 会把一个不该再被问的字段教给模型");
    }

    // 探针数据

    private MetaMetricEntity metric(String bizName) {
        return MetaMetricEntity.builder()
                .code(METRIC_CODE)
                .bizName(bizName)
                .expr("SUM(amount)")
                .requires(REQUIRES)
                .aliases(ALIASES)
                .caliber(MetricCaliberVO.of("不含退款，仅统计已支付", "status = 1"))
                .unit("元")
                .description("探针用指标")
                .defaultTimeCol("created_at")
                .priority(7)
                .reviewStatus(ReviewStatusEnumVO.CONFIRMED)
                .build();
    }

    private void insertProbeTable() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO meta_table (dataset_id, name, biz_name, tenant_id)"
                    + " VALUES ('" + PROBE_DATASET + "', 'probe_table', '探针表', " + PROBE_TENANT + ")");
        }
    }

    private void insertProbeColumn(String name, boolean archived) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO meta_column"
                    + " (dataset_id, table_name, name, biz_name, data_type, role, tenant_id, archived)"
                    + " VALUES ('" + PROBE_DATASET + "', 'probe_table', '" + name + "', '" + name + "',"
                    + " 'numeric', 'MEASURE', " + PROBE_TENANT + ", " + archived + ")");
        }
    }

    private void deleteProbeRows() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM meta_metric WHERE dataset_id = '" + PROBE_DATASET + "'");
            statement.executeUpdate("DELETE FROM meta_table WHERE dataset_id = '" + PROBE_DATASET + "'");
        }
    }
}
