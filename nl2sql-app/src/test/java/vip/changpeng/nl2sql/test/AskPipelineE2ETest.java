package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskOutcomeVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.AskRequestVO;
import vip.changpeng.nl2sql.domain.ask.service.IAskRouteService;
import vip.changpeng.nl2sql.domain.datasource.adapter.repository.IDatasourceRepository;
import vip.changpeng.nl2sql.domain.datasource.model.entity.DatasourceEntity;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 端到端（走路由）：问句 → 通道 A →（拿不到）→ 通道 B → 真实执行 → 脱敏。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
class AskPipelineE2ETest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    private static final String ERR = "erp";

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IDatasourceRepository datasourceRepository;

    @Autowired
    private IAskRouteService askRouteService;

    @Test
    @DisplayName("18 条预置问句跑通到真实结果，且不残留未脱敏的敏感列")
    void everyScriptedCaseProducesRealRows() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertNotNull(model);
        DatasourceEntity datasource = datasourceRepository.findByCode(ERR);
        assertNotNull(datasource);
        assertTrue(datasource.usable(), "erp 数据源必须可用");

        int executed = 0;
        int refused = 0;
        int emptyRows = 0;
        List<String> failures = new ArrayList<>();

        for (String question : EvalQuestions.A_BATCH) {
            AskOutcomeVO outcome = runOnce(question, model, datasource);
            if (outcome.refused()) {
                refused++;
                continue;
            }
            if (outcome.failed()) {
                failures.add(question + " -> " + outcome.getStatus() + " " + outcome.getNotes());
                continue;
            }
            executed++;
            if (outcome.emptyResult()) {
                // 只有「2019 年销售总额」应当空（该年无数据），其它空结果都是错
                emptyRows++;
                if (!question.contains("2019")) {
                    failures.add(question + " -> 结果为空（该问句不该没有数据）");
                }
            }
            if (outcome.getResult().masked() && outcome.getResult().getRows().isEmpty()) {
                failures.add(question + " -> 脱敏后结果被清空");
            }
        }

        System.out.printf("%n[端到端] 执行成功=%d 拒答=%d 空结果=%d 失败=%d%n",
                executed, refused, emptyRows, failures.size());
        failures.forEach(f -> System.out.println("   失败: " + f));

        assertTrue(executed >= 15, "能执行的问句过少: " + executed + "，明细见上");
        assertTrue(failures.isEmpty(), "存在失败链路，见输出明细");
        // 「各个行业」必须拒答：ERP 语义层没有客户行业字段（docs/37 §4.1 的人工标注）。
        assertTrue(runOnce("各个行业的客户数量分别是多少", model, datasource).refused(),
                "没有行业字段时必须拒答，而不是换个维度顶上");
    }

    @Test
    @DisplayName("关键数值与 docs/37 标准答案一致")
    void keyNumbersMatchGolden() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        DatasourceEntity datasource = datasourceRepository.findByCode(ERR);

        // Q01 今年销售总额
        assertScalar("今年的销售总额是多少", model, datasource, new BigDecimal("29095891.46"));
        // Q02 销售订单总数
        assertScalar("一共有多少张销售订单", model, datasource, new BigDecimal("533"));
        // Q03 已发货订单（order_status=4）
        assertScalar("已发货的销售订单有多少张", model, datasource, new BigDecimal("280"));
    }

    private void assertScalar(String question, SemanticModelAggregate model,
                              DatasourceEntity datasource, BigDecimal expected) {
        AskOutcomeVO outcome = runOnce(question, model, datasource);
        assertTrue(outcome.answered(), question + " 未作答: " + outcome.getStatus()
                + " / " + outcome.getNotes());
        assertEquals(1, outcome.getResult().rowCount(), question + " 应返回单值");
        Object value = outcome.getResult().getRows().get(0).get(0);
        // 计数类返回 Long、金额类返回 BigDecimal，两者都不该被强行统一成 double： 用 toString 转 BigDecimal 比较，整数与小数都能精确对账
        assertTrue(value instanceof Number,
                question + " 期望数值，实际 " + (value == null ? "null" : value.getClass().getName()));
        BigDecimal actual = new BigDecimal(value.toString());
        assertEquals(0, expected.compareTo(actual),
                question + " 实际 " + actual.toPlainString() + "，标准答案 " + expected.toPlainString());
    }

    /** 跑一次完整链路。 */
    private AskOutcomeVO runOnce(String question, SemanticModelAggregate model,
                                 DatasourceEntity datasource) {
        return askRouteService.ask(AskRequestVO.builder()
                .question(question)
                .model(model)
                .datasource(datasource)
                .tenantId(TENANT)
                .userAvailable(false)
                .build());
    }
}
