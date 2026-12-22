package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaColumnEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaMetricEntity;
import vip.changpeng.nl2sql.domain.meta.model.entity.MetaTableEntity;
import vip.changpeng.nl2sql.domain.meta.model.valobj.ColumnRoleEnumVO;
import vip.changpeng.nl2sql.domain.meta.model.valobj.MetricCaliberVO;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.ITermLookupPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.entity.SchemaChunkEntity;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.impl.SchemaRecallServiceImpl;
import vip.changpeng.nl2sql.infrastructure.adapter.port.HashEmbeddingPort;
import vip.changpeng.nl2sql.types.common.RecallConstants;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 召回规则测试。 */
class RecallServiceTest {

    private final HashEmbeddingPort embeddingPort = new HashEmbeddingPort(RecallConstants.EMBEDDING_DIMENSION);

    // 模型

    private MetaColumnEntity column(String table, String name, String bizName, ColumnRoleEnumVO role) {
        return MetaColumnEntity.builder()
                .tableName(table).name(name).bizName(bizName).dataType("numeric").role(role)
                .queryable(true).sensitive(false).build();
    }

    private MetaTableEntity orderTable() {
        return MetaTableEntity.builder()
                .name("t_order").bizName("订单").queryable(true).sensitive(false)
                .columns(List.of(
                        column("t_order", "amount", "金额", ColumnRoleEnumVO.MEASURE),
                        column("t_order", "status", "状态", ColumnRoleEnumVO.ENUM),
                        column("t_order", "created_at", "下单时间", ColumnRoleEnumVO.TIME)))
                .build();
    }

    private MetaTableEntity customerTable() {
        return MetaTableEntity.builder()
                .name("t_customer").bizName("客户").queryable(true).sensitive(false)
                .columns(List.of(column("t_customer", "name", "客户名称", ColumnRoleEnumVO.DIM)))
                .build();
    }

    private MetaTableEntity secretTable() {
        return MetaTableEntity.builder()
                .name("t_secret").bizName("内部工资表").queryable(true).sensitive(true)
                .columns(List.of(column("t_secret", "salary", "工资", ColumnRoleEnumVO.MEASURE)))
                .build();
    }

    private MetaMetricEntity amountMetric() {
        return MetaMetricEntity.builder()
                .code("order_amount").bizName("订单金额").expr("SUM(t_order.amount)")
                .requires(List.of("t_order"))
                .caliber(MetricCaliberVO.of("订单金额合计", null))
                .aliases(List.of("销售额", "营业额"))
                .build();
    }

    private SemanticModelAggregate model(MetaTableEntity... extraTables) {
        List<MetaTableEntity> tables = new ArrayList<>(List.of(orderTable(), customerTable(), secretTable()));
        tables.addAll(List.of(extraTables));
        return new SemanticModelAggregate("erp", tables, List.of(), List.of(amountMetric()));
    }

    // 内存仓储

    /** 只实现召回用到的四个方法；chunks 由用例直接给定 */
    private static class FakeChunkRepository implements ISchemaChunkRepository {

        private String indexVersion;

        private List<SchemaChunkEntity> searchResult = List.of();

        FakeChunkRepository(String indexVersion) {
            this.indexVersion = indexVersion;
        }

        @Override
        public List<SchemaChunkEntity> searchByVector(String datasetCode, float[] queryVector,
                                                      int topK, double minScore) {
            return searchResult;
        }

        @Override
        public List<SchemaChunkEntity> listByDataset(String datasetCode) {
            return searchResult;
        }

        @Override
        public String currentIndexVersion(String datasetCode) {
            return indexVersion;
        }

        @Override
        public void replaceAll(String datasetCode, Long tenantId, String indexVersion,
                              List<SchemaChunkEntity> chunks) {
            this.indexVersion = indexVersion;
        }

        @Override
        public int countByDataset(String datasetCode) {
            return searchResult.size();
        }
    }

    /** 空词典：绝大多数用例都该跑在"没配词典"的基线上，保证接入不改变原行为 */
    private static final ITermLookupPort NO_TERMS = datasetCode -> List.of();

    private RecallResultVO recall(String question, SemanticModelAggregate model, FakeChunkRepository repository) {
        return recall(question, model, repository, NO_TERMS);
    }

    private RecallResultVO recall(String question, SemanticModelAggregate model,
                                  FakeChunkRepository repository, ITermLookupPort terms) {
        return new SchemaRecallServiceImpl(embeddingPort, repository, terms).recall(question, model);
    }

    // 用例

    @Test
    @DisplayName("业务词典把口语说法翻成规范叫法后，关键词通道能命中原本命中不到的指标")
    void termExpansionMakesKeywordHit() {
        SemanticModelAggregate model = model();
        FakeChunkRepository repository = new FakeChunkRepository(null);
        // 「流水」在语义层里不存在：没有词典时这句只能走 fallback
        RecallResultVO before = recall("上个月流水多少", model, repository);
        assertTrue(before.isFallback(), "没有词典时这句不该命中任何指标");

        ITermLookupPort terms = datasetCode -> List.of(ITermLookupPort.TermHit.builder()
                .term("流水").targetType("METRIC").targetRef("order_amount").build());
        RecallResultVO after = recall("上个月流水多少", model, repository, terms);

        assertFalse(after.isFallback(), resultNotes(after));
        assertTrue(after.metricCodes().contains("order_amount"), resultNotes(after));
        assertTrue(after.getTables().contains("t_order"), resultNotes(after));
        assertTrue(after.getNotes().stream().anyMatch(n -> n.contains("业务词典")), resultNotes(after));
    }

    @Test
    @DisplayName("词典读失败或指向已删对象时降级为原召回，不让问答挂掉")
    void termLookupFailureDegradesQuietly() {
        ITermLookupPort broken = datasetCode -> {
            throw new IllegalStateException("meta_term 不可用");
        };
        RecallResultVO result = recall("上个月销售额是多少", model(),
                new FakeChunkRepository(null), broken);
        assertTrue(result.metricCodes().contains("order_amount"), resultNotes(result));

        ITermLookupPort stale = datasetCode -> List.of(ITermLookupPort.TermHit.builder()
                .term("流水").targetType("METRIC").targetRef("deleted_metric").build());
        RecallResultVO staleResult = recall("上个月流水多少", model(),
                new FakeChunkRepository(null), stale);
        assertTrue(staleResult.isFallback(), "指向已删指标的词不该制造命中");
    }

    private String resultNotes(RecallResultVO result) {
        return "notes=" + result.getNotes() + " hits=" + result.getHits()
                + " tables=" + result.getTables();
    }

    @Test
    @DisplayName("指标同义词命中后，它的依赖表被一起召回（否则编译期才发现表不在范围）")
    void metricSynonymBringsItsTable() {
        RecallResultVO result = recall("上个月销售额是多少", model(), new FakeChunkRepository(null));

        assertTrue(result.getTables().contains("t_order"), result.getTables().toString());
        assertTrue(result.metricCodes().contains("order_amount"), result.metricCodes().toString());
        assertFalse(result.emptyResult());
        assertFalse(result.isFallback());
    }

    @Test
    @DisplayName("一个都没命中时退化取前几张可查表，并如实标记 fallback")
    void noMatchFallsBack() {
        RecallResultVO result = recall("今天天气怎么样", model(), new FakeChunkRepository(null));

        assertTrue(result.isFallback());
        // 三张表里有一张是敏感表，可检索的只有两张：兜底也不能把它带出来
        assertEquals(2, result.getTables().size(), result.getTables().toString());
        assertFalse(result.getTables().contains("t_secret"));
    }

    @Test
    @DisplayName("索引模式与当前 embedding 不一致时跳过向量通道，并说明原因")
    void indexVersionMismatchSkipsVector() {
        FakeChunkRepository repository = new FakeChunkRepository("dashscope:text-embedding-v3");

        RecallResultVO result = recall("销售额", model(), repository);

        assertFalse(result.isVectorUsed());
        assertTrue(result.getNotes().stream().anyMatch(note -> note.contains("跳过向量召回")),
                result.getNotes().toString());
        assertEquals("hash", result.getVectorMode());
    }

    @Test
    @DisplayName("索引不存在时只用关键词召回，不报错")
    void missingIndexSkipsVector() {
        RecallResultVO result = recall("销售额", model(), new FakeChunkRepository(null));

        assertFalse(result.isVectorUsed());
        assertTrue(result.getNotes().stream().anyMatch(note -> note.contains("还没有索引")),
                result.getNotes().toString());
    }

    @Test
    @DisplayName("向量命中的表进入范围，并向调用方暴露得分与命中方式")
    void vectorHitAddsTable() {
        FakeChunkRepository repository = new FakeChunkRepository(HashEmbeddingPort.MODE);
        repository.searchResult = List.of(SchemaChunkEntity.builder()
                .datasetCode("erp").chunkType("TABLE").refKey("t_customer")
                .content("客户 客户名称").score(0.82).build());

        // 问句刻意不含任何业务名，否则关键词会先命中同一张表，向量命中就看不出来了
        RecallResultVO result = recall("换个角度看看这批数据", model(), repository);

        assertTrue(result.isVectorUsed());
        assertTrue(result.getTables().contains("t_customer"), result.getTables().toString());
        assertTrue(result.getHits().stream().anyMatch(hit -> hit.byVector()
                && "t_customer".equals(hit.getRefKey())));
    }

    @Test
    @DisplayName("敏感表永不进入召回：问句里提到它的业务名也一样")
    void sensitiveTableIsNeverRecalled() {
        RecallResultVO result = recall("内部工资表里工资多少", model(), new FakeChunkRepository(null));

        assertFalse(result.getTables().contains("t_secret"), result.getTables().toString());
    }

    @Test
    @DisplayName("命中表超过阈值时标记范围过宽，供上层决定换通道")
    void scopeTooWideIsFlagged() {
        MetaTableEntity[] extras = new MetaTableEntity[6];
        for (int i = 0; i < extras.length; i++) {
            extras[i] = MetaTableEntity.builder()
                    .name("t_extra" + i).bizName("扩展表" + i).queryable(true).sensitive(false)
                    .columns(List.of(column("t_extra" + i, "val", "扩展值" + i, ColumnRoleEnumVO.DIM)))
                    .build();
        }
        StringBuilder question = new StringBuilder("订单 客户 内部工资表");
        for (int i = 0; i < extras.length; i++) {
            question.append(" 扩展表").append(i);
        }

        RecallResultVO result = recall(question.toString(), model(extras), new FakeChunkRepository(null));

        assertTrue(result.isScopeTooWide(), result.getTables().toString());
    }

    @Test
    @DisplayName("空问句直接返回空结果，不做无意义的召回")
    void blankQuestionReturnsEmpty() {
        RecallResultVO result = recall("  ", model(), new FakeChunkRepository(null));

        assertTrue(result.emptyResult());
        assertTrue(result.getNotes().stream().anyMatch(note -> note.contains("无法召回")));
    }

    @Test
    @DisplayName("语义层为空时召回为空，不抛异常")
    void emptyModelReturnsEmpty() {
        RecallResultVO result = recall("销售额", new SemanticModelAggregate("empty",
                List.of(), List.of(), List.of()), new FakeChunkRepository(null));

        assertTrue(result.emptyResult());
    }

    @Test
    @DisplayName("语义层不覆盖的问题：返回的候选表要标记为低置信，不能让上层当成真命中")
    void uncoveredQuestionIsLowConfidence() {
        FakeChunkRepository repository = new FakeChunkRepository(HashEmbeddingPort.MODE);
        // 0.4593 是真实 text-embedding-v3 上「张三的工资是多少」对订单模型的最高分
        repository.searchResult = List.of(SchemaChunkEntity.builder()
                .datasetCode("erp").chunkType("COLUMN").refKey("t_order.amount")
                .content("金额").score(0.4593).build());

        RecallResultVO result = recall("张三的工资是多少", model(), repository);

        assertTrue(result.isVectorUsed());
        assertFalse(result.isConfidence());
        assertTrue(result.getNotes().stream().anyMatch(note -> note.contains("置信度不足")),
                result.getNotes().toString());
    }

    @Test
    @DisplayName("向量最高分过门槛即判为可信：即使关键词一个都没命中")
    void highScoreIsConfident() {
        FakeChunkRepository repository = new FakeChunkRepository(HashEmbeddingPort.MODE);
        repository.searchResult = List.of(SchemaChunkEntity.builder()
                .datasetCode("erp").chunkType("COLUMN").refKey("t_order.amount")
                .content("金额").score(0.5734).build());

        RecallResultVO result = recall("上个月卖了多少钱", model(), repository);

        assertTrue(result.isConfidence());
        assertTrue(result.getTables().contains("t_order"), result.getTables().toString());
    }

    @Test
    @DisplayName("关键词命中即判为可信：向量拉不到不代表不知道问的是什么")
    void keywordHitIsConfident() {
        // 索引不存在，向量通道整个跳过
        RecallResultVO result = recall("销售额是多少", model(), new FakeChunkRepository(null));

        assertTrue(result.isConfidence());
    }

    @Test
    @DisplayName("相对截断只收敛长尾，不能把指标一起切掉（切掉指标整条问答就废了）")
    void relativeCutoffKeepsMetric() {
        FakeChunkRepository repository = new FakeChunkRepository(HashEmbeddingPort.MODE);
        // 复刻实测分布：客户表 0.5902 是头部，指标 0.4635 明显更低但必须留下
        repository.searchResult = List.of(
                SchemaChunkEntity.builder().datasetCode("erp").chunkType("TABLE")
                        .refKey("t_customer").content("客户").score(0.5902).build(),
                SchemaChunkEntity.builder().datasetCode("erp").chunkType("METRIC")
                        .refKey("order_amount").content("订单金额").score(0.4635).build(),
                SchemaChunkEntity.builder().datasetCode("erp").chunkType("COLUMN")
                        .refKey("t_order.status").content("状态").score(0.31).build());

        RecallResultVO result = recall("每个客户分别贡献多少", model(), repository);

        assertTrue(result.metricCodes().contains("order_amount"), result.metricCodes().toString());
        assertTrue(result.getNotes().stream().anyMatch(note -> note.contains("相对截断")),
                result.getNotes().toString());
        assertEquals(2, result.getHits().size(), result.getHits().toString());
    }
}
