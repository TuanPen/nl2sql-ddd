package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.impl.ResultMaskServiceImpl;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 结果脱敏。 */
class ResultMaskTest {

    private final ResultMaskServiceImpl maskService = new ResultMaskServiceImpl();

    private SemanticModelAggregate model() {
        MetaTableEntity customer = MetaTableEntity.builder()
                .name("md_customer").bizName("客户").queryable(true).sensitive(false)
                .columns(List.of(
                        column("md_customer", "customer_name", "客户名称", false),
                        column("md_customer", "contact_phone", "联系电话", true)))
                .build();
        // 另一张表也有 remark，但它不敏感：裸列名 remark 的所有同名项并非全敏感， 这时不该一律掩掉
        MetaTableEntity order = MetaTableEntity.builder()
                .name("sd_sales_order").bizName("销售订单").queryable(true).sensitive(false)
                .columns(List.of(
                        column("sd_sales_order", "remark", "备注", false),
                        column("sd_sales_order", "total_amount", "订单金额", false)))
                .build();
        return new SemanticModelAggregate("erp", List.of(customer, order), List.of(), List.of());
    }

    private MetaColumnEntity column(String table, String name, String bizName, boolean sensitive) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName)
                .dataType("varchar").role(ColumnRoleEnumVO.DIM)
                .queryable(true).sensitive(sensitive).build();
    }

    private QueryResultVO result(List<String> columns, List<List<Object>> rows) {
        return new QueryResultVO(columns, rows, false, 12L, List.of());
    }

    @Test
    @DisplayName("带表前缀的敏感列被替换，非敏感列原样")
    void masksQualifiedSensitiveColumn() {
        QueryResultVO masked = maskService.mask(result(
                List.of("md_customer.customer_name", "md_customer.contact_phone"),
                List.of(Arrays.asList("嘉兴正泰", "13800138000"))), model());

        assertEquals("嘉兴正泰", masked.value(0, "md_customer.customer_name"));
        assertEquals("******", masked.value(0, "md_customer.contact_phone"));
        assertEquals(List.of("md_customer.contact_phone"), masked.getMaskedColumns());
        assertTrue(masked.masked());
    }

    @Test
    @DisplayName("裸列名唯一指向敏感列时也掩")
    void masksBareSensitiveColumn() {
        QueryResultVO masked = maskService.mask(result(
                List.of("contact_phone"), List.of(Arrays.asList("13800138000"))), model());

        assertEquals("******", masked.value(0, "contact_phone"));
    }

    @Test
    @DisplayName("裸列名有非敏感同名项时不掩：不能因为撞名把正常字段吞掉")
    void doesNotMaskAmbiguousBareName() {
        // remark 只在 sd_sales_order 出现且不敏感
        QueryResultVO masked = maskService.mask(result(
                List.of("remark"), List.of(Arrays.asList("加急"))), model());

        assertEquals("加急", masked.value(0, "remark"));
        assertFalse(masked.masked());
    }

    @Test
    @DisplayName("空值不掩：null 本身没有信息，掩了会让用户以为查询失败")
    void keepsNullUntouched() {
        QueryResultVO masked = maskService.mask(result(
                List.of("md_customer.contact_phone"),
                List.of(Arrays.asList((Object) null))), model());

        assertEquals(null, masked.value(0, "md_customer.contact_phone"));
        // 列仍记入 maskedColumns：前端据此提示"该列已隐藏"
        assertEquals(List.of("md_customer.contact_phone"), masked.getMaskedColumns());
    }

    @Test
    @DisplayName("没有敏感列时原样返回，不重建对象")
    void returnsSameInstanceWhenNothingSensitive() {
        QueryResultVO original = result(
                List.of("sd_sales_order.total_amount"),
                List.of(List.of(new BigDecimal("29095891.46"))));

        QueryResultVO masked = maskService.mask(original, model());

        assertFalse(masked.masked());
        assertEquals(original.getRows(), masked.getRows());
    }

    @Test
    @DisplayName("多行全部替换，不只是第一行")
    void masksEveryRow() {
        QueryResultVO masked = maskService.mask(result(
                List.of("md_customer.contact_phone"),
                List.of(List.of("13800138000"), List.of("13900139000"))), model());

        assertEquals("******", masked.value(0, "md_customer.contact_phone"));
        assertEquals("******", masked.value(1, "md_customer.contact_phone"));
    }
}
