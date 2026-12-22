package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IQueryExecutePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryOptionsVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.QueryResultVO;
import vip.changpeng.nl2sql.domain.ask.service.IFreeformService;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 通道 B 的真实档探针（通道 B 的退出条件）。 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "NL2SQL_RUN_LLM_EVAL", matches = "1")
class FreeformSqlE2ETest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    private static final String QUESTION = "平均每张销售订单包含多少个订单行";

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IRecallService recallService;

    @Autowired
    private IFreeformService freeformService;

    @Autowired
    private IQueryExecutePort queryExecutePort;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @Autowired
    private ILlmPort llmPort;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("语义层没覆盖的问题能走 B 出数，且不写计划缓存")
    void freeformProducesExecutableSqlWithoutTouchingPlanCache() throws Exception {
        assertTrue(llmPort.realModel(), "本探针需要真实模型，当前档位 " + llmPort.mode());
        assertTrue(freeformService.available(), "通道 B 未启用");

        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertNotNull(model);
        DatasourceEntity datasource = datasourceRepository.findByCode("erp");
        assertNotNull(datasource);
        assertTrue(datasource.usable());

        RecallResultVO recall = recallService.recall(QUESTION, model);
        assertFalse(recall.emptyResult(), "召回为空，B 不会启动");
        assertFalse(recall.isScopeTooWide(), "召回范围过宽，B 不会启动");

        int before = cacheRows();
        FreeformOutcomeVO outcome = freeformService.propose(FreeformRequestVO.builder()
                .question(QUESTION)
                .recall(recall)
                .dialect(SqlDialectEnumVO.fromJdbcUrl(datasource.getJdbcUrl()))
                .dbProduct(datasource.getDbProduct())
                .build(), model);

        System.out.printf("%n[通道B] status=%s rounds=%d%n  sql=%s%n  assumptions=%s%n  notes=%s%n",
                outcome.getStatus(), outcome.getRounds(), outcome.getSql(),
                outcome.getAssumptions(), outcome.getNotes());

        assertTrue(outcome.executable(), "通道 B 没产出可执行 SQL: " + outcome.getStatus()
                + " / " + outcome.getNotes());
        assertTrue(outcome.getSql().toLowerCase().contains("limit"), "网关必须补上行数上限");

        QueryResultVO result = queryExecutePort.execute(datasource, outcome.getSql(),
                null, QueryOptionsVO.defaults());
        assertTrue(result.rowCount() >= 1, "SQL 执行后没有结果");
        Object value = result.getRows().get(0).get(0);
        assertTrue(value instanceof Number, "平均值应当是数值，实际 " + value);
        assertTrue(((Number) value).doubleValue() > 0, "平均值应当大于 0，实际 " + value);

        // 真正的约束验证：B 走完全程，语义计划缓存的行数必须一个不增
        assertEquals(before, cacheRows(),
                "通道 B 往 semantic_plan_cache 写了数据。B 不缓存：它命中率低，"
                        + "而缓存一条猜出来的 SQL 会让错误对所有人长期生效");
    }

    private int cacheRows() throws Exception {
        String norm = PlanCacheKeyVO.normalizeQuestion(QUESTION);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select count(*) from semantic_plan_cache where question_norm = ?")) {
            statement.setString(1, norm);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
