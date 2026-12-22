package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaRelationEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.RelationTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.ChunkTypeEnumVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallHitVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 提示词的字段完备性（提示词字段完备性调整）。 */
class PromptColumnExpansionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 15);

    // 模型

    private MetaColumnEntity column(String table, String name, String bizName,
                                    ColumnRoleEnumVO role, String dataType) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName).dataType(dataType).role(role)
                .queryable(true).sensitive(false).build();
    }

    /** 客户表：name 与 level 是相邻列，正是"只命中一列就学不到命名惯例"的现场 */
    private MetaTableEntity customerTable() {
        MetaColumnEntity level = MetaColumnEntity.builder()
                .tableName("t_customer").name("customer_level").bizName("客户等级")
                .dataType("varchar").role(ColumnRoleEnumVO.ENUM).queryable(true).sensitive(false)
                .options(new LinkedHashMap<>(Map.of("A", "战略", "B", "重点")))
                .build();
        return MetaTableEntity.builder()
                .name("t_customer").bizName("客户档案").grain("一个客户")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_customer", "id", "客户号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_customer", "customer_code", "客户编码", ColumnRoleEnumVO.DIM, "varchar"),
                        column("t_customer", "customer_name", "客户全称", ColumnRoleEnumVO.DIM, "varchar"),
                        level,
                        column("t_customer", "region", "所属区域", ColumnRoleEnumVO.DIM, "varchar")))
                .build();
    }

    /** 订单表：夹了三类"不该进 prompt"的列，各自代表一类真实数据缺陷。 */
    private MetaTableEntity orderTable() {
        return MetaTableEntity.builder()
                .name("t_order").bizName("销售订单").grain("一张订单")
                .queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "id", "订单号", ColumnRoleEnumVO.ID, "bigint"),
                        column("t_order", "customer_id", "客户", ColumnRoleEnumVO.FK, "bigint"),
                        column("t_order", "legacy_id", "历史客户", ColumnRoleEnumVO.DIM, "bigint"),
                        column("t_order", "amount", "金额", ColumnRoleEnumVO.MEASURE, "MONEY"),
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM, "varchar"),
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME, "DATETIME")))
                .build();
    }

    private SemanticModelAggregate model(MetaTableEntity... extraTables) {
        List<MetaTableEntity> tables = new ArrayList<>(List.of(orderTable(), customerTable()));
        tables.addAll(List.of(extraTables));
        MetaMetricEntity amount = MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order")).unit("元").defaultTimeCol("t_order.created_at").build();
        MetaRelationEntity relation = MetaRelationEntity.builder()
                .leftTable("t_order").leftColumn("customer_id")
                .rightTable("t_customer").rightColumn("id")
                .relType(RelationTypeEnumVO.MANY_TO_ONE).build();
        return new SemanticModelAggregate("erp", tables, List.of(relation), List.of(amount));
    }

    private RecallResultVO recall(List<String> tables, List<String> hitColumns,
                                  boolean scopeTooWide) {
        List<RecallHitVO> hits = new ArrayList<>();
        for (String table : tables) {
            hits.add(RecallHitVO.builder().refKey(table).chunkType(ChunkTypeEnumVO.TABLE)
                    .score(1.0).matchedBy("keyword").build());
        }
        for (String column : hitColumns) {
            hits.add(RecallHitVO.builder().refKey(column).chunkType(ChunkTypeEnumVO.COLUMN)
                    .score(0.6).matchedBy("keyword").build());
        }
        return new RecallResultVO(tables, hits, true, "hash", false, scopeTooWide, true, List.of());
    }

    private String renderColumns(SemanticModelAggregate model, RecallResultVO recall) {
        PromptServiceImpl service = new PromptServiceImpl(List.of(new IrPromptStrategy(PromptLayoutEnumVO.LEGACY)));
        PromptPairVO pair = service.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.ASK_IR).question("按客户看金额").model(model)
                .recall(recall).today(TODAY).build());
        String system = pair.getSystem();
        int start = system.indexOf("【可用字段】");
        return start < 0 ? "" : system.substring(start);
    }

    // 用例

    @Test
    @DisplayName("召回一张表就展开整张表：相邻列必须都在，模型才能归纳命名惯例")
    void recalledTableIsExpandedToAllColumns() {
        // 只命中 customer_name 一列，这正是旧实现下模型"只看到 1 个字段"的场景
        String fields = renderColumns(model(), recall(List.of("t_customer"), List.of("t_customer.customer_name"), false));

        assertTrue(fields.contains("t_customer.customer_name"), "命中的列当然要在");
        assertTrue(fields.contains("t_customer.customer_code"), "相邻列不带出来，模型就学不到 code/name 这套命名");
        assertTrue(fields.contains("t_customer.customer_level"), "等级列必须出现，否则「战略客户」只能靠猜");
        assertTrue(fields.contains("t_customer.region"), "区域列必须出现");
        assertTrue(fields.contains("战略"), "枚举取值要一起给：这是标签到编码翻译的唯一依据");
    }

    @Test
    @DisplayName("名字像主键的列挡在门外：内省把外键标成 DIM 时靠名字兜住")
    void keyLikeColumnsAreHiddenEvenWhenRoleSaysDim() {
        String fields = renderColumns(model(), recall(List.of("t_order"), List.of(), false));

        assertFalse(fields.contains("t_order.customer_id"), "角色是 FK，不该出现");
        assertFalse(fields.contains("t_order.id"), "角色是 ID，不该出现");
        assertFalse(fields.contains("t_order.legacy_id"),
                "角色被错标成 DIM，但名字是 *_id：一旦出现模型就会拿它分组，结果表全是数字");
        assertTrue(fields.contains("t_order.status"), "正常枚举列不受影响");
    }

    @Test
    @DisplayName("不可查询的列不出现：备注/审计字段只会诱导模型写错时间与口径")
    void notQueryableColumnsAreHidden() {
        MetaTableEntity withRemark = MetaTableEntity.builder()
                .name("t_order").bizName("销售订单").queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM, "varchar"),
                        MetaColumnEntity.builder()
                                .tableName("t_order").name("remark").bizName("备注")
                                .dataType("varchar").role(ColumnRoleEnumVO.DIM)
                                .queryable(false).sensitive(false).build()))
                .build();
        SemanticModelAggregate model = new SemanticModelAggregate("erp", List.of(withRemark),
                List.of(), List.of());

        String fields = renderColumns(model, recall(List.of("t_order"), List.of(), false));

        assertFalse(fields.contains("t_order.remark"), "queryable=false 的列不能给模型");
    }

    @Test
    @DisplayName("命中的度量列要保留：问句说了金额，那一列就是这次要用的")
    void hitMeasureColumnSurvives() {
        String fields = renderColumns(model(), recall(List.of("t_order"), List.of("t_order.amount"), false));

        assertTrue(fields.contains("t_order.amount"), "度量列不进整表展开，但命中时必须补上");
        assertTrue(fields.contains("MONEY"), "类型要显示成物理类型");
    }

    @Test
    @DisplayName("范围过宽时不展开：警告说没有完整字段清单，就不能前后矛盾")
    void wideScopeSkipsExpansion() {
        String fields = renderColumns(model(), recall(List.of("t_customer"), List.of(), true));

        assertFalse(fields.contains("t_customer.region"), "范围过宽时只该给命中的列，不给整表展开");
        assertTrue(fields.isEmpty(), "一个命中列都没有时整段不出现，空标题会让模型以为有字段没显示");
    }

    @Test
    @DisplayName("列太多时按整表剪枝并如实说明：半张表的清单比没有更误导")
    void truncationIsDeclared() {
        List<MetaColumnEntity> many = new ArrayList<>();
        for (int i = 0; i < 90; i++) {
            many.add(column("t_huge", "col_" + i, "字段" + i, ColumnRoleEnumVO.DIM, "varchar"));
        }
        MetaTableEntity huge = MetaTableEntity.builder()
                .name("t_huge").bizName("大表").queryable(true).sensitive(false)
                .columns(many).build();

        String fields = renderColumns(model(huge),
                recall(List.of("t_huge", "t_customer"), List.of(), false));

        assertTrue(fields.contains("其余表的字段未列出"), "剪了就必须说，否则模型把残缺清单当全集");
        assertTrue(fields.contains("t_huge.col_0"), "第一张表整体保留，不做「列到一半停下」");
        assertFalse(fields.contains("t_customer.region"), "超预算的那张表整表不展开");
    }

    @Test
    @DisplayName("角色码冒充物理类型时不显示：不要把导入缺陷再放大一遍")
    void roleCodeIsNotShownAsType() {
        MetaTableEntity broken = MetaTableEntity.builder()
                .name("t_order").bizName("销售订单").queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM, "ENUM"),
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME, "DATETIME")))
                .build();
        SemanticModelAggregate model = new SemanticModelAggregate("erp", List.of(broken),
                List.of(), List.of());

        String fields = renderColumns(model, recall(List.of("t_order"), List.of(), false));

        assertFalse(fields.contains("类型: ENUM"), "data_type 被写成角色码时不能当类型展示");
        assertTrue(fields.contains("类型: DATETIME"), "真实物理类型照常显示");
    }

    @Test
    @DisplayName("可用表段给出业务名与粒度：没有它，事实表与明细表只能靠表名猜")
    void tableSectionCarriesBizNameAndGrain() {
        PromptServiceImpl service = new PromptServiceImpl(List.of(new IrPromptStrategy(PromptLayoutEnumVO.LEGACY)));
        String system = service.build(PromptContextVO.builder()
                .scene(PromptSceneEnumVO.ASK_IR).question("按客户看金额").model(model())
                .recall(recall(List.of("t_order", "t_customer"), List.of(), false)).today(TODAY).build())
                .getSystem();

        int start = system.indexOf("【可用表】");
        assertTrue(start > 0, "可用表段必须存在");
        String section = system.substring(start, system.indexOf("【可用指标】"));
        assertTrue(section.contains("t_order | 销售订单 | 粒度: 一张订单"), "粒度决定能不能从这张表算总量");
        assertTrue(section.contains("t_customer | 客户档案"), "业务名让模型分得清事实表与维表");
    }
}
