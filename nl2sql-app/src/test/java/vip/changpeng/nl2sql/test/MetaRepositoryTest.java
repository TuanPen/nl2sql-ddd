package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语义模型仓储集成测试。 */
@SpringBootTest
@Transactional
class MetaRepositoryTest {

    private static final String DATASET = "test_ds";

    private static final Long TENANT = 1L;

    @Resource
    private IMetaRepository metaRepository;

    @Resource
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seed() {
        jdbcTemplate.update("DELETE FROM meta_column WHERE dataset_id = ?", DATASET);
        jdbcTemplate.update("DELETE FROM meta_metric WHERE dataset_id = ?", DATASET);
        jdbcTemplate.update("DELETE FROM meta_relation WHERE dataset_id = ?", DATASET);
        jdbcTemplate.update("DELETE FROM meta_table WHERE dataset_id = ?", DATASET);

        jdbcTemplate.update("""
                INSERT INTO meta_table (dataset_id, name, biz_name, description, aliases, ord, grain,
                                        is_queryable, is_sensitive, reviewed, tenant_id)
                VALUES (?, 't_order', '订单', '订单主表', ARRAY['orders','单据'], 0, '一笔订单',
                        true, false, true, ?)
                """, DATASET, TENANT);

        jdbcTemplate.update("""
                INSERT INTO meta_table (dataset_id, name, biz_name, description, aliases, ord, grain,
                                        is_queryable, is_sensitive, reviewed, tenant_id)
                VALUES (?, 't_cost', '成本', '内部成本表', ARRAY[]::text[], 1, '一行成本',
                        true, true, true, ?)
                """, DATASET, TENANT);

        jdbcTemplate.update("""
                INSERT INTO meta_column (dataset_id, table_name, name, biz_name, data_type, role,
                                         aliases, options, ord, queryable, is_nullable, sample_values,
                                         reviewed, tenant_id, sensitive)
                VALUES (?, 't_order', 'status', '订单状态', 'text', 'ENUM',
                        ARRAY['状态','单据状态'], '{"1":"待付款","2":"已付款"}'::jsonb, 1, true, false,
                        '["待付款","已付款"]'::jsonb, true, ?, null)
                """, DATASET, TENANT);

        jdbcTemplate.update("""
                INSERT INTO meta_column (dataset_id, table_name, name, biz_name, data_type, role,
                                         aliases, options, ord, queryable, is_nullable, sample_values,
                                         reviewed, tenant_id, sensitive)
                VALUES (?, 't_order', 'id', '订单主键', 'bigint', 'ID',
                        ARRAY[]::text[], null, 0, true, false, null, true, ?, null)
                """, DATASET, TENANT);

        jdbcTemplate.update("""
                INSERT INTO meta_metric (dataset_id, code, biz_name, expr, requires, base_filter,
                                         unit, description, aliases, default_time_col, caliber_desc,
                                         priority, reviewed, tenant_id)
                VALUES (?, 'order_amount', '订单金额', 'SUM(amount)', ARRAY['t_order'], 'status = 1',
                        '元', '已支付订单金额合计', ARRAY['金额','销售额'], 'created_at',
                        '不含退款、仅统计已支付', 0, true, ?)
                """, DATASET, TENANT);

        jdbcTemplate.update("""
                INSERT INTO meta_relation (dataset_id, left_table, left_column, right_table,
                                           right_column, rel_type, description, reviewed, tenant_id)
                VALUES (?, 't_order', 'customer_id', 't_customer', 'id', 'MANY_TO_ONE',
                        '订单 -> 客户', true, ?)
                """, DATASET, TENANT);
    }

    @Test
    void should_load_tables_and_columns_as_one_snapshot() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);

        assertEquals(DATASET, model.getDatasetCode());
        assertEquals(2, model.getTables().size());

        MetaTableEntity order = model.findTable("t_order").orElseThrow();
        assertEquals("订单", order.getBizName());
        assertEquals(List.of("orders", "单据"), order.getAliases(), "text[] 应还原为列表");
        assertEquals("一笔订单", order.getGrain());
        assertEquals(2, order.getColumns().size());

        MetaColumnEntity status = model.findColumn("t_order.status").orElseThrow();
        assertEquals(ColumnRoleEnumVO.ENUM, status.getRole());
        assertEquals(List.of("状态", "单据状态"), status.getAliases());
        assertEquals("待付款", status.getOptions().get("1"), "jsonb 枚举字典应解析成功");
        assertEquals(List.of("待付款", "已付款"), status.getSampleValues());
    }

    @Test
    void should_accept_object_shaped_sample_values() {
        // 库字段注释与旧工程写的是「值 → 出现次数」；只按 List<String> 解析时 每张表都会刷一条 WARN，而最需要样例值的枚举列恰恰是样例全丢的那一个
        jdbcTemplate.update("""
                UPDATE meta_column SET sample_values = '{"待付款": 12, "已付款": 8}'::jsonb
                WHERE dataset_id = ? AND table_name = 't_order' AND name = 'status'
                """, DATASET);

        MetaColumnEntity status = metaRepository.load(DATASET, TENANT)
                .findColumn("t_order.status").orElseThrow();

        // jsonb 不保证键顺序，别按插入顺序断言
        assertEquals(2, status.getSampleValues().size());
        assertTrue(status.getSampleValues().containsAll(List.of("待付款", "已付款")),
                "对象形状要取出字段名（值本身），不能整列丢空");
    }

    @Test
    void should_parse_metric_caliber_into_two_parts() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        MetaMetricEntity metric = model.findMetric("order_amount").orElseThrow();

        assertEquals("SUM(amount)", metric.getExpr());
        assertEquals(List.of("t_order"), metric.getRequires());
        assertEquals("不含退款、仅统计已支付", metric.getCaliber().publicText());
        assertEquals("status = 1", metric.getCaliber().getBaseFilter());
        assertTrue(metric.hasDefaultTimeColumn());
    }

    @Test
    void should_exclude_sensitive_table_from_retrieval() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);

        List<String> retrievable = model.retrievableTables().stream()
                .map(MetaTableEntity::getName)
                .toList();

        assertEquals(List.of("t_order"), retrievable);
        assertFalse(retrievable.contains("t_cost"));
    }

    @Test
    void should_return_empty_snapshot_when_dataset_has_no_meta() {
        SemanticModelAggregate model = metaRepository.load("not_exists_dataset", TENANT);

        assertTrue(model.isEmpty());
        assertTrue(model.getMetrics().isEmpty());
        assertTrue(model.getRelations().isEmpty());
    }
}
