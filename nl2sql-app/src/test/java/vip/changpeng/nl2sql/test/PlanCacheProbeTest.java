package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IPlanCachePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.IrPlanVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.PlanCacheKeyVO;
import vip.changpeng.nl2sql.domain.ask.service.IIrPlanService;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 计划缓存的验证用例：同一句话问两遍，第二遍必须命中且不再调模型。 */
@SpringBootTest
class PlanCacheProbeTest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    private static final String QUESTION = "已发货的销售订单有多少张";

    @Autowired
    private IIrPlanService irPlanService;

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IPlanCachePort planCachePort;

    @Autowired
    private ILlmPort llmPort;

    @Autowired
    private IPromptService promptService;

    @Test
    @DisplayName("同一问句两遍：第二遍命中缓存，不再调模型")
    void secondCallHitsCache() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                "1".equals(System.getenv("NL2SQL_RUN_LLM_EVAL")),
                "需要真实模型：设置 NL2SQL_RUN_LLM_EVAL=1 才跑（2 次模型调用，约 10 秒）");

        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertFalse(model.isEmpty(), "语义层为空，跑不了这个探针");

        PlanCacheKeyVO key = new PlanCacheKeyVO(DATASET, TENANT, QUESTION, llmPort.mode(),
                promptService.profile(PromptSceneEnumVO.ASK_IR),
                metaRepository.semanticDigest(DATASET, TENANT));
        // 先清掉上一次跑剩下的，否则"首轮"会直接命中，探针就变成了空转
        planCachePort.evict(key);
        try {
            long start = System.nanoTime();
            IrPlanVO first = irPlanService.plan(QUESTION, model, TENANT);
            long firstMs = (System.nanoTime() - start) / 1_000_000;

            start = System.nanoTime();
            IrPlanVO second = irPlanService.plan(QUESTION, model, TENANT);
            long secondMs = (System.nanoTime() - start) / 1_000_000;

            System.out.printf("%n[计划缓存] 首轮 %dms 命中=%s | 次轮 %dms 命中=%s%n",
                    firstMs, first.isCacheHit(), secondMs, second.isCacheHit());
            System.out.println("[计划缓存] 首轮 notes=" + first.getNotes());
            System.out.println("[计划缓存] 次轮 notes=" + second.getNotes());

            assertTrue(first.executable(), "首轮没产出计划，缓存无从谈起: " + first.getNotes());
            assertFalse(first.isCacheHit(), "首轮不该命中");
            assertTrue(second.isCacheHit(), "第二遍没命中，说明 key 每次都变了: " + second.getNotes());
            assertTrue(second.executable());
            assertTrue(secondMs < firstMs,
                    "命中缓存却没变快（首轮 " + firstMs + "ms，次轮 " + secondMs + "ms）");
        } finally {
            planCachePort.evict(key);
        }
    }
}
