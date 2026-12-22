package vip.changpeng.nl2sql.test;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 预置脚本档下的链路整体性验证：问句 → 召回 → 提示词 → IR → 校验 → SQL。 */
@SpringBootTest(properties = "nl2sql.llm.provider=scripted")
class ScriptedPipelineTest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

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

    @Autowired
    private IPromptService promptService;

    @Test
    @DisplayName("脚本档为预置脚本，且不冒充真实模型")
    void usesScriptedPort() {
        assertEquals("scripted", llmPort.mode());
        assertFalse(llmPort.realModel(), "脚本档必须 realModel=false，否则通道 B 与自愈会被启用");
    }

    @Test
    @DisplayName("18 条预置问句能跑到 SQL，拒答条目如实拒答")
    void everyScriptedCaseReachesSql() {
        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        assertNotNull(model);

        int compiled = 0;
        int refused = 0;
        List<String> failures = new ArrayList<>();

        for (String question : EvalQuestions.A_BATCH) {
            RecallResultVO recall = recallService.recall(question, model);
            PromptPairVO pair = promptService.build(PromptContextVO.builder()
                    .scene(PromptSceneEnumVO.ASK_IR).question(question)
                    .model(model).recall(recall).build());
            LlmResponseVO response = llmPort.complete(LlmRequestVO.json(pair.messages()));

            // 桩必须逐条标记来源：混进一个 REAL，验证结论就不可信了
            assertEquals(LlmOriginEnumVO.SCRIPTED, response.getOrigin(),
                    "脚本档响应必须标 SCRIPTED: " + question);

            IrParseResultVO parsed = irParsePort.parse(response.getContent());
            if (parsed.refused()) {
                refused++;
                continue;
            }
            if (parsed.failed()) {
                failures.add(question + " -> 解析失败: " + parsed.getError());
                continue;
            }
            IrValidateResultVO validated = validateService.validate(parsed.getIr(), model, question);
            if (!validated.executable()) {
                failures.add(question + " -> 阻断: " + validated.blockingSummary());
                continue;
            }
            String sql;
            try {
                sql = compileService.compile(validated.getIr(), model, SqlDialectEnumVO.MYSQL).getSql();
            } catch (RuntimeException e) {
                failures.add(question + " -> 编译异常: " + e.getMessage());
                continue;
            }
            if (sql == null || sql.isBlank()) {
                failures.add(question + " -> 编译出空 SQL");
                continue;
            }
            compiled++;
        }

        System.out.printf("%n[脚本档] 可编译=%d 拒答=%d 失败=%d%n", compiled, refused, failures.size());
        failures.forEach(f -> System.out.println("   失败: " + f));

        // 录制时只收能编译的输出，回放应当逐条复现；掉下去说明 prompt 形状或校验语义变了， 那份 fixture 需要重新录制 —— 这正是这个断言要逼出来的信号
        assertTrue(compiled >= 15, "可编译条数过少: " + compiled + "，失败明细见上");
        assertTrue(refused >= 1, "应当至少有一条拒答（人工标注为无行业字段的那条）");
        assertTrue(failures.isEmpty(), "存在失败条目，见输出明细");
    }
}
