package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.DimensionVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.FilterVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.MetricRefVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 计划缓存的落库行为与语义指纹。 */
@SpringBootTest
class PlanCacheRepositoryTest {

    /** 指纹探针专用数据集编码，用完即删，不影响任何真实数据集 */
    private static final String PROBE_DATASET = "zzz_digest_probe";

    private static final long PROBE_TENANT = 999L;

    @Autowired
    private IPlanCachePort planCachePort;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private DataSource dataSource;

    private PlanCacheKeyVO key(String question) {
        return new PlanCacheKeyVO("t100_erp", 100L, question, "openai-compatible:deepseek-chat",
                "legacy", metaRepository.semanticDigest("t100_erp", 100L));
    }

    private QueryIRVO plan() {
        QueryIRVO ir = new QueryIRVO();
        ir.setMetrics(List.of(new MetricRefVO("order_amount", null)));
        ir.setDimensions(List.of(new DimensionVO("md_customer.customer_level", "DAY")));
        ir.setFilters(List.of(new FilterVO("sd_sales_order.order_status", "EQ", List.of("4"))));
        ir.setOrderBy("DESC");
        ir.setLimit(20);
        ir.setSortByTime(Boolean.TRUE);
        return ir;
    }

    @Test
    @DisplayName("IR 的 jsonb 往返不丢字段：丢了不会报错，只会悄悄少一个条件")
    void planRoundTripsThroughJsonb() {
        PlanCacheKeyVO key = key("p52 往返测试 " + System.nanoTime());
        try {
            planCachePort.save(key, plan());

            Optional<QueryIRVO> restored = planCachePort.find(key);
            assertTrue(restored.isPresent(), "刚写进去就查不到，说明写入与读取的 key 不一致");

            QueryIRVO ir = restored.get();
            assertEquals("order_amount", ir.getMetrics().get(0).getCode());
            assertEquals("md_customer.customer_level", ir.getDimensions().get(0).getField());
            assertEquals("DAY", ir.getDimensions().get(0).getGrain());
            assertEquals("sd_sales_order.order_status", ir.getFilters().get(0).getField());
            assertEquals(List.of("4"), ir.getFilters().get(0).getValues(),
                    "枚举编码丢了会让过滤条件永远匹配不上，结果 0 行");
            assertEquals("DESC", ir.getOrderBy());
            assertEquals(20, ir.getLimit());
            assertTrue(ir.timeSorted(), "排序意图丢了，排行会变成按字母序");
        } finally {
            planCachePort.evict(key);
        }
    }

    @Test
    @DisplayName("淘汰之后再查就没有了：复验失败的计划不能留着反复失败")
    void evictedPlanIsGone() {
        PlanCacheKeyVO key = key("p52 淘汰测试 " + System.nanoTime());
        planCachePort.save(key, plan());
        assertTrue(planCachePort.find(key).isPresent());

        planCachePort.evict(key);

        assertTrue(planCachePort.find(key).isEmpty());
    }

    @Test
    @DisplayName("没写过的问句查不到，且不抛异常：缓存是旁路，不能因为查不到就报错")
    void missingKeyReturnsEmpty() {
        assertTrue(planCachePort.find(key("p52 从未写过 " + System.nanoTime())).isEmpty());
    }

    @Test
    @DisplayName("语义指纹稳定且按数据集隔离：稳定才谈得上命中，隔离才不会串数据集")
    void digestIsStableAndDatasetScoped() {
        String first = metaRepository.semanticDigest("t100_erp", 100L);
        String second = metaRepository.semanticDigest("t100_erp", 100L);
        String other = metaRepository.semanticDigest("erp", 1L);

        assertEquals(first, second, "同一份语义层两次算出不同的指纹，缓存永远命中不了");
        assertNotEquals(first, other, "两个数据集共用一个指纹，A 的计划会喂给 B");
        assertFalse(first.isBlank());
    }

    @Test
    @DisplayName("元数据改一个字节，指纹就变：这是缓存失效的唯一依据")
    void digestChangesWhenMetaChanges() throws Exception {
        deleteProbe();
        try {
            insertProbe("原始业务名");
            String before = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

            updateProbe("改过的业务名");
            String after = metaRepository.semanticDigest(PROBE_DATASET, PROBE_TENANT);

            assertNotEquals(before, after,
                    "改元数据指纹不变，等于缓存永不失效——现象是「改了指标口径，答案还是老口径」");
        } finally {
            deleteProbe();
        }
    }

    // 探针数据

    private void insertProbe(String bizName) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "INSERT INTO meta_table (dataset_id, name, biz_name, tenant_id) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, PROBE_DATASET);
            ps.setString(2, "probe_table");
            ps.setString(3, bizName);
            ps.setLong(4, PROBE_TENANT);
            ps.executeUpdate();
        }
    }

    private void updateProbe(String bizName) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "UPDATE meta_table SET biz_name = ? WHERE dataset_id = ?")) {
            ps.setString(1, bizName);
            ps.setString(2, PROBE_DATASET);
            ps.executeUpdate();
        }
    }

    private void deleteProbe() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM meta_table WHERE dataset_id = '" + PROBE_DATASET + "'");
        }
    }
}
