package vip.changpeng.nl2sql.test;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaValidateResultVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.service.IMetaValidateService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 元数据自检规则测试。 */
@SpringBootTest
class MetaValidateServiceTest {

    @Resource
    private IMetaValidateService metaValidateService;

    private MetaColumnEntity column(String table, String name, ColumnRoleEnumVO role,
                                    Map<String, String> options) {
        return MetaColumnEntity.builder()
                .tableName(table)
                .name(name)
                .bizName(name + "业务名")
                .dataType("text")
                .role(role)
                .options(options)
                .build();
    }

    private MetaTableEntity cleanOrderTable() {
        return MetaTableEntity.builder()
                .name("t_order")
                .bizName("订单")
                .grain("一笔订单")
                .queryable(true)
                .sensitive(false)
                .columns(List.of(
                        column("t_order", "id", ColumnRoleEnumVO.ID, null),
                        column("t_order", "status", ColumnRoleEnumVO.ENUM, Map.of("1", "待付款")),
                        column("t_order", "created_at", ColumnRoleEnumVO.TIME, null)))
                .build();
    }

    private MetaMetricEntity cleanMetric() {
        return MetaMetricEntity.builder()
                .code("order_amount")
                .bizName("订单金额")
                .expr("SUM(amount)")
                .requires(List.of("t_order"))
                .defaultTimeCol("created_at")
                .caliber(MetricCaliberVO.of("仅统计已支付", "status = 1"))
                .priority(0)
                .build();
    }

    private SemanticModelAggregate modelWith(MetaTableEntity table, MetaMetricEntity metric,
                                             MetaRelationEntity relation) {
        return new SemanticModelAggregate("erp",
                table == null ? List.of() : List.of(table),
                relation == null ? List.of() : List.of(relation),
                metric == null ? List.of() : List.of(metric));
    }

    @Test
    void should_pass_clean_model() {
        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(cleanOrderTable(), cleanMetric(), null));

        assertTrue(result.isClean(), "干净模型不应报任何问题，实际：" + result.issues());
        assertEquals(0, result.errorCount());
    }

    @Test
    void should_report_missing_table_business_name() {
        MetaTableEntity table = cleanOrderTable();
        table.setBizName("");

        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(table, cleanMetric(), null));

        assertTrue(result.hasError());
        assertTrue(result.issues().stream()
                .anyMatch(issue -> issue.getTarget().equals("table:t_order")));
    }

    @Test
    void should_warn_enum_column_without_dictionary() {
        MetaTableEntity table = cleanOrderTable();
        table.getColumns().stream()
                .filter(column -> "status".equals(column.getName()))
                .forEach(column -> column.setOptions(Map.of()));

        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(table, cleanMetric(), null));

        assertFalse(result.hasError(), "字典缺失只应告警，不应阻断");
        assertTrue(result.warnCount() >= 1);
    }

    @Test
    void should_error_when_metric_requires_missing_table() {
        MetaMetricEntity metric = cleanMetric();
        metric.setRequires(List.of("t_not_exists"));

        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(cleanOrderTable(), metric, null));

        assertTrue(result.hasError());
        assertTrue(result.issues().stream()
                .anyMatch(issue -> issue.getMessage().contains("依赖的表不存在")));
    }

    @Test
    void should_error_when_default_time_column_is_not_time_role() {
        MetaMetricEntity metric = cleanMetric();
        metric.setDefaultTimeCol("status");

        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(cleanOrderTable(), metric, null));

        assertTrue(result.hasError());
        assertTrue(result.issues().stream()
                .anyMatch(issue -> issue.getMessage().contains("默认时间列")));
    }

    @Test
    void should_error_when_relation_endpoint_missing() {
        MetaRelationEntity relation = MetaRelationEntity.builder()
                .leftTable("t_order")
                .leftColumn("customer_id")
                .rightTable("t_customer")
                .rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE)
                .build();

        MetaValidateResultVO result = metaValidateService.validate(
                modelWith(cleanOrderTable(), cleanMetric(), relation));

        assertTrue(result.hasError());
        assertTrue(result.issues().stream()
                .anyMatch(issue -> issue.getMessage().contains("列不存在")
                        || issue.getMessage().contains("表不存在")));
    }

    @Test
    void should_return_clean_result_for_null_model() {
        MetaValidateResultVO result = metaValidateService.validate(null);

        assertTrue(result.isClean());
    }
}
