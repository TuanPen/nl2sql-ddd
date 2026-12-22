package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实档探针：A 答不了时， 路由自己 把问题交给 B 并出数。 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "NL2SQL_RUN_LLM_EVAL", matches = "1")
class AskRouteE2ETest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    private static final String QUESTION = "平均每张销售订单包含多少个订单行";

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @Autowired
    private IAskRouteService askRouteService;

    @Autowired
    private ILlmPort llmPort;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("A 无指标可用时，路由自动交给 B 并出数")
    void routerFallsBackToFreeformAndProducesRows() throws Exception {
        assertTrue(llmPort.realModel(), "本探针需要真实模型，当前档位 " + llmPort.mode());

        SemanticModelAggregate full = metaRepository.load(DATASET, TENANT);
        assertNotNull(full);
        // 只保留表与关系、清空指标：模拟"刚内省完、指标还没配"的数据集
        SemanticModelAggregate tablesOnly = new SemanticModelAggregate(
                full.getDatasetCode(), full.getTables(), full.getRelations(), List.of());

        DatasourceEntity datasource = datasourceRepository.findByCode("erp");
        assertNotNull(datasource);
        assertTrue(datasource.usable());

        int before = cacheRows();

        AskOutcomeVO outcome = askRouteService.ask(AskRequestVO.builder()
                .question(QUESTION)
                .model(tablesOnly)
                .datasource(datasource)
                .tenantId(TENANT)
                // 一次性接口没有澄清出口，必须让 B 直接带假设出数
                .userAvailable(false)
                .build());

        System.out.printf("%n[路由] status=%s channel=%s rows=%d%n  sql=%s%n  assumptions=%s%n  notes=%s%n",
                outcome.getStatus(), outcome.getChannel(),
                outcome.getResult() == null ? -1 : outcome.getResult().rowCount(),
                outcome.getSql(), outcome.getAssumptions(), outcome.getNotes());

        assertTrue(outcome.getNotes().stream().anyMatch(n -> n.contains("通道 A")),
                "必须先走过通道 A，而不是直接甩给 B: " + outcome.getNotes());
        assertTrue(outcome.byFreeform(),
                "没有指标时 A 不可能产出计划，答案应由 B 给出，实际走的是 " + outcome.getChannel());
        assertTrue(outcome.answered(), "B 应当出数，实际 " + outcome.getStatus()
                + " / " + outcome.getNotes());

        assertNotNull(outcome.getSql());
        assertTrue(outcome.getSql().toLowerCase().contains("limit"), "网关必须补上行数上限");
        Object value = outcome.getResult().getRows().get(0).get(0);
        assertTrue(value instanceof Number, "平均值应当是数值，实际 " + value);
        assertTrue(((Number) value).doubleValue() > 0, "平均值应当大于 0，实际 " + value);

        // B 不缓存：行数只可能因为 A 的复验淘汰而减少，绝不会因为 B 而增加
        assertTrue(cacheRows() <= before,
                "通道 B 往 semantic_plan_cache 写了数据。B 不缓存：缓存一条猜出来的 SQL "
                        + "会让错误对所有人长期生效");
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
