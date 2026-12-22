package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.types.common.Identifiers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 全限定名的解析与切分。 */
class QualifiedNameResolveTest {

    private static MetaTableEntity table(String name, String... columns) {
        return MetaTableEntity.builder()
                .name(name)
                .bizName(name)
                .queryable(true)
                .sensitive(false)
                .reviewStatus(ReviewStatusEnumVO.CONFIRMED)
                .columns(java.util.Arrays.stream(columns)
                        .map(c -> MetaColumnEntity.builder()
                                .tableName(name)
                                .name(c)
                                .bizName(c)
                                .role(ColumnRoleEnumVO.DIM)
                                .reviewStatus(ReviewStatusEnumVO.CONFIRMED)
                                .build())
                        .toList())
                .build();
    }

    private static SemanticModelAggregate model(MetaTableEntity... tables) {
        // 构造器签名是 (datasetCode, tables, relations, metrics)，注意 relations 在 metrics 前
        return new SemanticModelAggregate("ds", List.of(tables), List.of(), List.of());
    }

    // 切分

    @Test
    @DisplayName("切分：三段名按最后一个点切，表名保留 schema 前缀")
    void split_three_part_name() {
        assertEquals("biz_demo.customer", Identifiers.tablePart("biz_demo.customer.region"));
        assertEquals("region", Identifiers.columnPart("biz_demo.customer.region"));
    }

    @Test
    @DisplayName("切分：两段名与无点名的退化行为")
    void split_two_part_and_bare() {
        assertEquals("customer", Identifiers.tablePart("customer.region"));
        assertEquals("region", Identifiers.columnPart("customer.region"));
        // 无点：整体当列名，表名为空（调用方据此判断"不是全限定名"）
        assertEquals("", Identifiers.tablePart("region"));
        assertEquals("region", Identifiers.columnPart("region"));
    }

    @Test
    @DisplayName("格式校验：三段名合法，四段名不合法")
    void qualified_allows_three_segments_only() {
        assertTrue(Identifiers.qualified("customer.region"));
        assertTrue(Identifiers.qualified("biz_demo.customer.region"), "schema 前缀是正常形态，不该被判非法");
        assertFalse(Identifiers.qualified("a.b.c.d"));
        assertFalse(Identifiers.qualified("region"));
    }

    // 查找

    @Test
    @DisplayName("查找：三段全限定名能命中（事故主场景）")
    void find_three_part_qualified() {
        SemanticModelAggregate m = model(table("biz_demo.customer", "id", "region"));

        assertTrue(m.findColumn("biz_demo.customer.region").isPresent(),
                "按第一个点切会得到 table=biz_demo，于是这一条必然找不到");
    }

    @Test
    @DisplayName("查找：模型省略 schema 时用唯一后缀兜底")
    void find_without_schema_prefix() {
        SemanticModelAggregate m = model(table("biz_demo.customer", "id", "region"));

        assertTrue(m.findColumn("customer.region").isPresent(),
                "模型常写 customer.region，而登记名是 biz_demo.customer");
    }

    @Test
    @DisplayName("查找：两张同尾名表时放弃，让别人报归属不唯一")
    void find_refuses_ambiguous_suffix() {
        SemanticModelAggregate m = model(
                table("biz_a.customer", "region"),
                table("biz_b.customer", "region"));

        assertTrue(m.findColumn("customer.region").isEmpty(),
                "同名不同 schema 时随便挑一张会把数字算错，必须放弃");
        assertTrue(m.findColumn("biz_a.customer.region").isPresent(), "全限定名仍然精确可查");
    }

    @Test
    @DisplayName("查找：列不存在时为空，不抛异常")
    void find_missing_returns_empty() {
        SemanticModelAggregate m = model(table("biz_demo.customer", "id"));

        assertTrue(m.findColumn("biz_demo.customer.nope").isEmpty());
        assertTrue(m.findColumn("nope").isEmpty());
        assertTrue(m.findColumn("").isEmpty());
        assertTrue(m.findColumn(null).isEmpty());
    }
}
