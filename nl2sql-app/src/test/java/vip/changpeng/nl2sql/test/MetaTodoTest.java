package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoItemVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetaTodoViewVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ReviewStatusEnumVO;
import vip.changpeng.nl2sql.domain.meta.service.impl.MetaTodoServiceImpl;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语义层体检的判定规则（纯计算，不连库）。 */
class MetaTodoTest {

    private final MetaTodoServiceImpl service = new MetaTodoServiceImpl();

    private static MetaColumnEntity column(String table, String name, String bizName,
                                           ColumnRoleEnumVO role, Boolean queryable,
                                           Map<String, String> options, ReviewStatusEnumVO review) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName).role(role)
                .queryable(queryable).options(options).reviewStatus(review)
                .build();
    }

    private static MetaTableEntity table(String name, ReviewStatusEnumVO review, MetaColumnEntity... cols) {
        return MetaTableEntity.builder()
                .name(name).bizName(name).reviewStatus(review)
                .columns(List.of(cols))
                .build();
    }

    private static MetaMetricEntity metric(String code, String baseFilter, ReviewStatusEnumVO review) {
        return MetaMetricEntity.builder()
                .code(code).bizName(code)
                .caliber(baseFilter == null ? MetricCaliberVO.empty() : MetricCaliberVO.of("口径", baseFilter))
                .reviewStatus(review)
                .build();
    }

    private static MetaRelationEntity relation(ReviewStatusEnumVO review) {
        return MetaRelationEntity.builder()
                .leftTable("a").leftColumn("x").rightTable("b").rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE).reviewStatus(review)
                .build();
    }

    private static SemanticModelAggregate model(List<MetaTableEntity> tables, List<MetaMetricEntity> metrics,
                                                List<MetaRelationEntity> relations) {
        return new SemanticModelAggregate("erp", tables, relations, metrics);
    }

    @Test
    @DisplayName("空语义层：指标为 0 + 没有关系，两条阻断项")
    void emptyModelHasTwoBlockers() {
        MetaTodoViewVO view = service.build(model(List.of(), List.of(), List.of()), false);

        assertEquals(2, view.getBlockers().size());
        assertTrue(view.getBlockers().stream().anyMatch(b -> "noMetric".equals(b.getKey())));
        assertTrue(view.getBlockers().stream().anyMatch(b -> "noRelation".equals(b.getKey())));
        assertEquals(0, view.getSummary().getMetrics());
    }

    @Test
    @DisplayName("索引落后是第三条阻断项")
    void staleIndexIsABlocker() {
        MetaTodoViewVO view = service.build(
                model(List.of(table("t", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(metric("m", "status='PAID'", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                true);

        assertEquals(1, view.getBlockers().size());
        assertEquals("indexStale", view.getBlockers().get(0).getKey());
        assertTrue(view.isIndexStale());
    }

    @Test
    @DisplayName("技术字段不计入缺业务名，但单独列一条待办")
    void technicalColumnsDoNotCountAsMissingBizName() {
        MetaTableEntity t = table("t", ReviewStatusEnumVO.CONFIRMED,
                column("t", "amount", "金额", ColumnRoleEnumVO.MEASURE, true, null, ReviewStatusEnumVO.CONFIRMED),
                column("t", "create_time", null, ColumnRoleEnumVO.TIME, false, null, ReviewStatusEnumVO.CONFIRMED),
                column("t", "del_flag", null, ColumnRoleEnumVO.ENUM, false, null, ReviewStatusEnumVO.CONFIRMED));

        MetaTodoViewVO view = service.build(
                model(List.of(t), List.of(metric("m", "1=1", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                false);

        // 两个技术字段都不进"缺业务名"
        assertTrue(view.getItems().stream().noneMatch(i -> "noBizName".equals(i.getKey())));
        assertEquals(2, view.getSummary().getNotQueryable());
        assertEquals(3, view.getSummary().getColumns());
        assertEquals(1, view.getSummary().getBusinessColumns());
    }

    @Test
    @DisplayName("枚举列缺字典要单独提示：翻译不回编码时筛选会查不到数且不报错")
    void enumWithoutOptions() {
        MetaTableEntity t = table("t", ReviewStatusEnumVO.CONFIRMED,
                column("t", "status", "状态", ColumnRoleEnumVO.ENUM, true, null, ReviewStatusEnumVO.CONFIRMED),
                column("t", "level", "等级", ColumnRoleEnumVO.ENUM, true,
                        Map.of("A", "甲"), ReviewStatusEnumVO.CONFIRMED));

        MetaTodoViewVO view = service.build(
                model(List.of(t), List.of(metric("m", "1=1", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                false);

        MetaTodoItemVO item = view.getItems().stream()
                .filter(i -> "enumNoDict".equals(i.getKey())).findFirst().orElseThrow();
        assertEquals(1, item.getCount());
        assertEquals(List.of("t.status"), item.getKeys());
    }

    @Test
    @DisplayName("指标缺口径进待办，且跳转筛选指向指标页")
    void metricWithoutFilter() {
        MetaTodoViewVO view = service.build(
                model(List.of(table("t", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(metric("m1", null, ReviewStatusEnumVO.CONFIRMED),
                                metric("m2", "status='PAID'", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                false);

        MetaTodoItemVO item = view.getItems().stream()
                .filter(i -> "metricNoFilter".equals(i.getKey())).findFirst().orElseThrow();
        assertEquals(1, item.getCount());
        assertEquals(List.of("m1"), item.getKeys());
        assertEquals("metricNoFilter", item.getFilter());
        assertEquals(1, view.getSummary().getMetricsWithoutFilter());
    }

    @Test
    @DisplayName("待确认拆两条且不重叠：列一条、表/指标/关系一条")
    void pendingReviewIsSplit() {
        MetaTableEntity draftTable = table("t1", ReviewStatusEnumVO.DRAFT,
                column("t1", "a", "A列", ColumnRoleEnumVO.DIM, true, null, ReviewStatusEnumVO.DRAFT));
        MetaTableEntity doneTable = table("t2", ReviewStatusEnumVO.CONFIRMED,
                column("t2", "b", "B列", ColumnRoleEnumVO.DIM, true, null, ReviewStatusEnumVO.CONFIRMED));

        MetaTodoViewVO view = service.build(
                model(List.of(draftTable, doneTable),
                        List.of(metric("m", "1=1", ReviewStatusEnumVO.DRAFT)),
                        List.of(relation(ReviewStatusEnumVO.DRAFT))),
                false);

        MetaTodoItemVO cols = view.getItems().stream()
                .filter(i -> "pendingColumn".equals(i.getKey())).findFirst().orElseThrow();
        MetaTodoItemVO other = view.getItems().stream()
                .filter(i -> "pendingOther".equals(i.getKey())).findFirst().orElseThrow();

        assertEquals(List.of("t1.a"), cols.getKeys());
        // 表 1 + 指标 1 + 关系 1
        assertEquals(3, other.getCount());
        assertNull(other.getFilter(), "表/指标/关系不在列列表里，没有可用的筛选");
        assertEquals(4, view.getSummary().getPendingReview());
    }

    @Test
    @DisplayName("建议项都带具体对象清单，不只给数量")
    void everyItemCarriesKeys() {
        MetaTableEntity t = table("t", ReviewStatusEnumVO.CONFIRMED,
                column("t", "amount", null, ColumnRoleEnumVO.MEASURE, true, null, ReviewStatusEnumVO.CONFIRMED));

        MetaTodoViewVO view = service.build(
                model(List.of(t), List.of(metric("m", null, ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                false);

        assertFalse(view.getItems().isEmpty());
        for (MetaTodoItemVO item : view.getItems()) {
            assertEquals(item.getCount(), item.getKeys().size(),
                    "数量必须与清单长度一致：" + item.getKey());
        }
    }

    @Test
    @DisplayName("语义层健康时不产生阻断项与待办")
    void healthyModelHasNoTodos() {
        MetaTableEntity t = table("t", ReviewStatusEnumVO.CONFIRMED,
                column("t", "amount", "金额", ColumnRoleEnumVO.MEASURE, true, null, ReviewStatusEnumVO.CONFIRMED));

        MetaTodoViewVO view = service.build(
                model(List.of(t), List.of(metric("m", "status='PAID'", ReviewStatusEnumVO.CONFIRMED)),
                        List.of(relation(ReviewStatusEnumVO.CONFIRMED))),
                false);

        assertTrue(view.getBlockers().isEmpty());
        assertTrue(view.getItems().isEmpty());
        assertEquals(1, view.getSummary().getMetrics());
        assertEquals(1, view.getSummary().getRelations());
    }
}
