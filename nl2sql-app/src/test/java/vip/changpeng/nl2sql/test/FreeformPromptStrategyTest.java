package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.FreeformPromptStrategy;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.compile.dialect.SqlDialectFactory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 通道 B 的提示词（通道 B）。 */
class FreeformPromptStrategyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 15);

    private static final String CAPABILITY_RULE = "你没有写 SQL 的权限";

    private MetaColumnEntity column(String table, String name, String bizName,
                                    ColumnRoleEnumVO role, String dataType) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName).dataType(dataType).role(role)
                .queryable(true).sensitive(false).build();
    }

    private SemanticModelAggregate model() {
        MetaColumnEntity status = MetaColumnEntity.builder()
                .tableName("t_order").name("status").bizName("订单状态")
                .dataType("varchar").role(ColumnRoleEnumVO.ENUM).queryable(true).sensitive(false)
                .options(new LinkedHashMap<>(Map.of("1", "待付款", "4", "已发货")))
                .build();
        MetaTableEntity order = MetaTableEntity.builder()
                .name("t_order").bizName("销售订单").grain("一张订单")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "id", "订单号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_order", "customer_id", "客户", ColumnRoleEnumVO.FK, "bigint"),
                        column("t_order", "amount", "金额", ColumnRoleEnumVO.MEASURE, "MONEY"),
                        status,
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME, "DATETIME")))
                .build();
        MetaTableEntity customer = MetaTableEntity.builder()
                .name("t_customer").bizName("客户档案").grain("一个客户")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_customer", "id", "客户号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_customer", "customer_name", "客户全称", ColumnRoleEnumVO.DIM, "varchar")))
                .build();
        MetaMetricEntity amount = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order"))
                .caliber(MetricCaliberVO.of("仅统计已支付订单", "t_order.status <> '0'"))
                .build();
        MetaRelationEntity relation = MetaRelationEntity.builder()
                .leftTable("t_order").leftColumn("customer_id")
                .rightTable("t_customer").rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE).build();
        return new SemanticModelAggregate("erp", List.of(order, customer), List.of(relation), List.of(amount));
    }

    private RecallResultVO recall() {
        List<RecallHitVO> hits = new ArrayList<>();
        hits.add(RecallHitVO.builder().refKey("t_order").chunkType(ChunkTypeEnumVO.TABLE)
                .score(1.0).matchedBy("keyword").build());
        hits.add(RecallHitVO.builder().refKey("t_order.amount").chunkType(ChunkTypeEnumVO.COLUMN)
                .score(0.6).matchedBy("keyword").build());
        hits.add(RecallHitVO.builder().refKey("order_amount").chunkType(ChunkTypeEnumVO.METRIC)
                .score(0.8).matchedBy("keyword").build());
        return new RecallResultVO(List.of("t_order"), hits, true, "hash", false, false, true, List.of());
    }

    private PromptServiceImpl prompts() {
        return new PromptServiceImpl(List.of(
                new IrPromptStrategy(PromptLayoutEnumVO.LEGACY),
                new FreeformPromptStrategy(new SqlDialectFactory())));
    }

    private PromptContextVO.PromptContextVOBuilder baseContext() {
        return PromptContextVO.builder()
                .question("每张订单平均有几个客户")
                .model(model())
                .recall(recall())
                .today(TODAY)
                .dialect(SqlDialectEnumVO.MYSQL)
                .dbProduct("MySQL 8.0");
    }

    /** 取某一段的内容：从标题到下一个空行。 */
    private String sectionOf(String text, String marker) {
        // 用最后一次出现：规则正文里也会提到「【可用表】」，第一次出现的是引用而不是段标题
        int start = text.lastIndexOf(marker);
        if (start < 0) {
            return "";
        }
        int end = text.indexOf("\n\n", start);
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    @Test
    @DisplayName("B 的规则与 A 相反：允许写 SQL，且不再出现「你没有写 SQL 的权限」")
    void freeformAllowsSqlWhileIrForbidsIt() {
        PromptServiceImpl service = prompts();
        String freeform = service.build(baseContext().scene(PromptSceneEnumVO.FREEFORM_SQL).build()).getSystem();
        String ir = service.build(baseContext().scene(PromptSceneEnumVO.ASK_IR).build()).getSystem();

        assertTrue(ir.contains(CAPABILITY_RULE), "通道 A 的规则基线变了，先确认是不是有意的");
        assertFalse(freeform.contains(CAPABILITY_RULE),
                "通道 B 里出现「没有写 SQL 权限」，模型会两件都不做——这是两条规则直接冲突");

        assertTrue(freeform.contains("直接在只读业务库上写一条 SQL"), "B 必须明确要求写 SQL");
        assertTrue(freeform.contains("单条 SELECT"), "只读约束要写进提示词，不能只靠网关");
    }

    @Test
    @DisplayName("B 的字段段保留 ID/FK（要写 JOIN），A 的字段段必须没有它们")
    void idColumnsAreVisibleToFreeformButNotToIr() {
        PromptServiceImpl service = prompts();
        String freeformTables = sectionOf(service.build(
                baseContext().scene(PromptSceneEnumVO.FREEFORM_SQL).build()).getSystem(), "【可用表】");
        String irFields = sectionOf(service.build(
                baseContext().scene(PromptSceneEnumVO.ASK_IR).build()).getSystem(), "【可用字段】");

        assertTrue(freeformTables.contains("id["), "B 要自己写 JOIN，主键必须给");
        assertTrue(freeformTables.contains("customer_id["), "外键必须给，否则写不出关联条件");
        assertTrue(freeformTables.contains("amount["), "度量列必须给，模型要自己 SUM");
        assertTrue(freeformTables.contains("4:已发货"), "枚举编码要一起给：B 不做中文转码");

        assertFalse(irFields.contains("t_order.id"), "A 的字段段给主键，模型就会拿它分组");
        assertFalse(irFields.contains("t_order.customer_id"), "A 的外键同理，JOIN 由编译器推导");
    }

    @Test
    @DisplayName("B 下发的是与召回表相接的关联边，不是整张关系图")
    void freeformCarriesRelationsTouchingRecalledTables() {
        String system = prompts().build(baseContext().scene(PromptSceneEnumVO.FREEFORM_SQL).build()).getSystem();

        assertTrue(system.contains("【表关联】"));
        assertTrue(system.contains("t_order.customer_id = t_customer.id"), "JOIN 条件必须由语义层给出，不能凭经验猜");
    }

    @Test
    @DisplayName("指标口径要摆出来：否则同一问题两条通道给出两个数字")
    void freeformCarriesMetricCaliberToAlignWithChannelA() {
        String system = prompts().build(baseContext().scene(PromptSceneEnumVO.FREEFORM_SQL).build()).getSystem();

        assertTrue(system.contains("口径参考"));
        assertTrue(system.contains("仅统计已支付订单"), "人话口径要出现");
        assertTrue(system.contains("t_order.status <> '0'"), "过滤条件要出现，否则 B 算出来的金额比 A 大");
    }

    @Test
    @DisplayName("澄清轮次用完：提示词里必须明确禁止再问")
    void lastClarifyRoundForbidsClarify() {
        String system = prompts().build(baseContext()
                .scene(PromptSceneEnumVO.FREEFORM_SQL)
                .clarifyLastRound(true)
                .build()).getSystem();

        assertTrue(system.contains("禁止输出 clarify"));
        assertTrue(system.contains("「你看着办」不是授权"), "含糊回答要判成拒绝，不能替用户挑口径");
    }

    @Test
    @DisplayName("没有用户可问：禁止澄清，但要求把自定口径写进 assumptions")
    void noUserModeForbidsClarifyAndRequiresAssumptions() {
        String system = prompts().build(baseContext()
                .scene(PromptSceneEnumVO.FREEFORM_SQL)
                .userAvailable(false)
                .build()).getSystem();

        assertTrue(system.contains("没有用户可问"));
        assertTrue(system.contains("禁止输出 clarify"));
        assertTrue(system.contains("assumptions"), "一次性接口必须让模型交代它替用户决定了什么");
    }

    @Test
    @DisplayName("用户段带已确认前提：B 是无状态的，不列出来模型会把同一个问题再问一遍")
    void userSegmentCarriesConfirmedPremises() {
        PromptPairVO pair = prompts().build(baseContext()
                .scene(PromptSceneEnumVO.FREEFORM_SQL)
                .confirmed(List.of("问：算金额还是数量？　答：数量"))
                .build());

        assertTrue(pair.getUser().contains("每张订单平均有几个客户"));
        assertTrue(pair.getUser().contains("2026-03-15"), "日期放用户段，写进系统段会让跨零点的前缀缓存失效");
        assertTrue(pair.getUser().contains("算金额还是数量"), "已确认前提必须显式列出");
        assertFalse(pair.getSystem().contains("2026-03-15"), "系统段不能出现当天日期");
    }
}
