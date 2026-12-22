package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptLayoutEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.impl.PromptServiceImpl;
import vip.changpeng.nl2sql.domain.llm.service.prompt.IrPromptStrategy;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/** 布局 A/B 探针（临时文件）：同一批真实问句在两种提示词布局下各跑一遍。 */
@SpringBootTest
class PromptLayoutAbTest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    /** docs/37 §4.1 的 A 批 20 条，与 fixture 录制共用同一份问句 */
    private String[] questions() {
        return EvalQuestions.A_BATCH;
    }

    @Autowired
    private IMetaRepository metaRepository;

    @Autowired
    private IRecallService recallService;

    @Autowired
    private IIrValidateService validateService;

    @Autowired
    private ISqlCompileService compileService;

    @Autowired
    private IIrParsePort irParsePort;

    @Autowired
    private ILlmPort llmPort;

    @Test
    @DisplayName("两种布局各跑 20 条：比可编译率与缓存命中率")
    void compareLayouts() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                "1".equals(System.getenv("NL2SQL_RUN_LLM_EVAL")),
                "需要真实模型：设置 NL2SQL_RUN_LLM_EVAL=1 才跑（40 次调用，约 30 秒）");
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertNotNull(model);
        System.out.println("[MODEL] dataset=" + DATASET + " tables=" + model.retrievableTables().size()
                + " metrics=" + model.getMetrics().size() + " llm=" + llmPort.mode()
                + " real=" + llmPort.realModel());

        for (PromptLayoutEnumVO layout : PromptLayoutEnumVO.values()) {
            runLayout(layout, model);
        }
    }

    private void runLayout(PromptLayoutEnumVO layout, SemanticModelAggregate model) {
        PromptServiceImpl prompts = new PromptServiceImpl(List.of(new IrPromptStrategy(layout)));
        int compiled = 0;
        int refused = 0;
        int unparsable = 0;
        long promptTokens = 0;
        long cachedTokens = 0;
        List<String> failures = new ArrayList<>();
        List<String> refusals = new ArrayList<>();

        for (String question : questions()) {
            RecallResultVO recall = recallService.recall(question, model);
            PromptPairVO pair = prompts.build(PromptContextVO.builder()
                    .scene(PromptSceneEnumVO.ASK_IR).question(question)
                    .model(model).recall(recall).build());
            LlmResponseVO response = llmPort.complete(LlmRequestVO.json(pair.messages()));
            promptTokens += response.getPromptTokens();
            cachedTokens += response.getCachedTokens();

            IrParseResultVO parsed = irParsePort.parse(response.getContent());
            if (parsed.refused()) {
                refused++;
                refusals.add(question + " -> " + parsed.getUnsupported());
                continue;
            }
            if (parsed.failed()) {
                unparsable++;
                failures.add(question + " -> 解析失败");
                continue;
            }
            IrValidateResultVO validated = validateService.validate(parsed.getIr(), model, question);
            if (!validated.executable()) {
                failures.add(question + " -> 阻断: " + validated.blockingSummary());
                continue;
            }
            try {
                compileService.compile(validated.getIr(), model, SqlDialectEnumVO.MYSQL);
                compiled++;
            } catch (RuntimeException e) {
                StringBuilder trace = new StringBuilder(e.getClass().getName() + ": " + e.getMessage());
                StackTraceElement[] st = e.getStackTrace();
                for (int i = 0; i < Math.min(4, st.length); i++) {
                    trace.append(" | ").append(st[i]);
                }
                failures.add(question + " -> 编译失败: " + trace);
            }
        }

        System.out.printf("%n[%s] 可编译=%d/%d 拒答=%d 解析失败=%d 命中率=%.1f%% (cached=%d/%d)%n",
                layout.getCode(), compiled, questions().length, refused, unparsable,
                promptTokens == 0 ? 0.0 : cachedTokens * 100.0 / promptTokens,
                cachedTokens, promptTokens);
        System.out.println("[SYS] system 长度=" + new IrPromptStrategy(layout).system(
                PromptContextVO.builder().scene(PromptSceneEnumVO.ASK_IR).question("x")
                        .model(model).recall(recallService.recall("x", model)).build()).length());
        failures.forEach(f -> System.out.println("   失败: " + f));
        // 拒答单独打：该拒答的（语义层没有的维度）与不该拒答的混在一起时， 只看"可编译 19/20"分不出是哪一种，会把退化当成正常
        refusals.forEach(r -> System.out.println("   拒答: " + r));
    }
}
