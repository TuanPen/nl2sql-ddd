package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricMatchVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语义模型聚合的规则测试。 */
class SemanticModelAggregateTest {

    private SemanticModelAggregate model;

    @BeforeEach
    void setUp() {
        MetaTableEntity order = MetaTableEntity.builder()
                .name("t_order")
                .bizName("订单")
                .queryable(true)
                .sensitive(false)
                .reviewStatus(ReviewStatusEnumVO.CONFIRMED)
                .columns(List.of(
                        column("t_order", "id", ColumnRoleEnumVO.ID),
                        column("t_order", "customer_id", ColumnRoleEnumVO.FK),
                        column("t_order", "amount", ColumnRoleEnumVO.MEASURE),
                        column("t_order", "status", ColumnRoleEnumVO.ENUM),
                        column("t_order", "created_at", ColumnRoleEnumVO.TIME),
                        column("t_order", "customer_name", ColumnRoleEnumVO.DIM)))
                .build();

        MetaTableEntity secret = MetaTableEntity.builder()
                .name("t_internal_cost")
                .bizName("内部成本")
                .queryable(true)
                .sensitive(true)
                .columns(List.of(column("t_internal_cost", "cost", ColumnRoleEnumVO.MEASURE)))
                .build();

        MetaMetricEntity amount = MetaMetricEntity.builder()
                .code("order_amount")
                .bizName("订单金额")
                .aliases(List.of("金额", "销售额"))
                .expr("SUM(amount)")
                .requires(List.of("t_order"))
                .caliber(MetricCaliberVO.of("不含退款、仅统计已支付", "status = 1"))
                .priority(0)
                .build();

        MetaMetricEntity sales = MetaMetricEntity.builder()
                .code("sales_amount")
                .bizName("销售金额")
                .aliases(List.of("销售额"))
                .expr("SUM(amount)")
                .requires(List.of("t_order"))
                .priority(5)
                .build();

        MetaMetricEntity orderCount = MetaMetricEntity.builder()
                .code("order_count")
                .bizName("订单数")
                .aliases(List.of("单量"))
                .expr("COUNT(1)")
                .requires(List.of("t_order"))
                .priority(0)
                .build();

        MetaRelationEntity relation = MetaRelationEntity.builder()
                .leftTable("t_order")
                .leftColumn("customer_id")
                .rightTable("t_customer")
                .rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE)
                .build();

        model = new SemanticModelAggregate("erp", List.of(order, secret),
                List.of(relation), List.of(amount, sales, orderCount));
    }

    private MetaColumnEntity column(String table, String name, ColumnRoleEnumVO role) {
        return MetaColumnEntity.builder()
                .tableName(table)
                .name(name)
                .bizName(name)
                .role(role)
                .reviewStatus(ReviewStatusEnumVO.CONFIRMED)
                .build();
    }

    @Test
    void should_locate_table_and_column_by_qualified_name() {
        assertTrue(model.findTable("T_ORDER").isPresent(), "表名查找应忽略大小写");
        assertTrue(model.findColumn("t_order.amount").isPresent());
        assertTrue(model.findColumn("t_order.status").isPresent());
        assertFalse(model.findColumn("t_order.not_exists").isPresent());
        assertFalse(model.findColumn("no_dot").isPresent());
    }

    @Test
    void should_only_expose_dim_enum_time_columns_to_prompt() {
        List<String> visible = model.promptVisibleColumns().stream()
                .map(MetaColumnEntity::getName)
                .toList();

        assertTrue(visible.containsAll(List.of("status", "created_at", "customer_name")));
        assertFalse(visible.contains("id"), "主键不应进 prompt");
        assertFalse(visible.contains("customer_id"), "外键不应进 prompt");
        assertFalse(visible.contains("amount"), "度量列不应单独进 prompt");
    }

    @Test
    void should_hide_sensitive_table_from_retrieval() {
        List<String> retrievable = model.retrievableTables().stream()
                .map(MetaTableEntity::getName)
                .toList();

        assertEquals(List.of("t_order"), retrievable);
        assertFalse(model.promptVisibleColumns().stream()
                .anyMatch(column -> "t_internal_cost".equals(column.getTableName())));
    }

    @Test
    void should_resolve_required_tables_from_metrics() {
        Set<String> tables = model.tablesRequiredBy(List.of("order_amount", "order_count"));

        assertEquals(Set.of("t_order"), tables);
        assertTrue(model.tablesRequiredBy(List.of()).isEmpty());
        assertTrue(model.tablesRequiredBy(List.of("not_exists")).isEmpty());
    }

    @Test
    void should_resolve_unique_metric_by_business_name() {
        MetricMatchVO match = model.resolveMetricByTerm("订单数");

        assertTrue(match.isMatched());
        assertEquals("order_count", match.matchedMetric().orElseThrow().getCode());
    }

    @Test
    void should_pick_highest_priority_when_alias_conflicts() {
        MetricMatchVO match = model.resolveMetricByTerm("销售额");

        assertTrue(match.isMatched(), "同义词冲突应按优先级仲裁");
        assertEquals("sales_amount", match.matchedMetric().orElseThrow().getCode());
    }

    @Test
    void should_refuse_to_guess_when_top_priority_ties() {
        MetaMetricEntity a = MetaMetricEntity.builder()
                .code("a").bizName("A").aliases(List.of("营收")).priority(1).build();
        MetaMetricEntity b = MetaMetricEntity.builder()
                .code("b").bizName("B").aliases(List.of("营收")).priority(1).build();

        SemanticModelAggregate tie = new SemanticModelAggregate("erp",
                List.of(), List.of(), List.of(a, b));

        MetricMatchVO match = tie.resolveMetricByTerm("营收");

        assertFalse(match.isMatched());
        assertTrue(match.isAmbiguous());
        assertEquals(2, match.getCandidates().size());
        assertTrue(match.candidateNames().containsAll(List.of("A", "B")));
    }

    @Test
    void should_return_none_when_term_not_matched() {
        MetricMatchVO match = model.resolveMetricByTerm("毛利率");

        assertFalse(match.isMatched());
        assertFalse(match.isAmbiguous());
        assertTrue(match.candidateNames().isEmpty());
    }

    @Test
    void should_traverse_relation_neighbors() {
        assertEquals(Set.of("t_customer"), model.neighborsOf("t_order"));
        assertEquals(Set.of("t_order"), model.neighborsOf("t_customer"));
        assertTrue(model.neighborsOf("unknown_table").isEmpty());
    }

    @Test
    void should_keep_caliber_text_public_and_sql_fragment_private() {
        MetricCaliberVO caliber = model.findMetric("order_amount").orElseThrow().getCaliber();

        assertEquals("不含退款、仅统计已支付", caliber.publicText());
        assertTrue(caliber.hasSqlFragment());
        assertFalse(caliber.toString().contains("status = 1"), "toString 不应泄露 SQL 片段");
    }

    @Test
    void should_fallback_caliber_text_when_absent() {
        MetricCaliberVO caliber = model.findMetric("sales_amount").orElseThrow().getCaliber();

        assertEquals(MetricCaliberVO.FALLBACK_TEXT, caliber.publicText());
        assertFalse(caliber.hasPublicText());
    }
}
