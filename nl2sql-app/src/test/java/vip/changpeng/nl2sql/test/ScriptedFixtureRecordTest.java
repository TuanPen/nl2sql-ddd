package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptContextVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptPairVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.PromptSceneEnumVO;
import vip.changpeng.nl2sql.domain.llm.service.IPromptService;
import vip.changpeng.nl2sql.domain.meta.adapter.repository.IMetaRepository;
import vip.changpeng.nl2sql.domain.meta.model.aggregate.SemanticModelAggregate;
import vip.changpeng.nl2sql.domain.retrieval.adapter.port.IEmbeddingPort;
import vip.changpeng.nl2sql.domain.retrieval.adapter.repository.ISchemaChunkRepository;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.RecallResultVO;
import vip.changpeng.nl2sql.domain.retrieval.model.valobj.SchemaIndexResultVO;
import vip.changpeng.nl2sql.domain.retrieval.service.IRecallService;
import vip.changpeng.nl2sql.domain.retrieval.service.ISchemaIndexService;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.SqlDialectEnumVO;
import vip.changpeng.nl2sql.domain.sqlgen.service.IIrValidateService;
import vip.changpeng.nl2sql.domain.sqlgen.service.ISqlCompileService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 录制工具：用真实模型跑 A 批 20 题，把能编译通过的原始输出写成预置脚本。 */
@SpringBootTest
class ScriptedFixtureRecordTest {

    private static final String DATASET = "t100_erp";

    private static final long TENANT = 100L;

    /** 写到 main 资源目录：fixture 是运行期资产，不是测试夹具 */
    private static final String OUTPUT = "src/main/resources/scripted/ir-cases.jsonl";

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

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ISchemaIndexService indexService;

    @Autowired
    private ISchemaChunkRepository chunkRepository;

    @Autowired
    private IEmbeddingPort embeddingPort;

    @Test
    @DisplayName("录制 A 批 20 题为预置脚本")
    void record() throws Exception {
        System.out.printf("[录制前置] env=%s llmMode=%s real=%s embedding=%s%n",
                System.getenv("NL2SQL_RECORD_FIXTURE"), llmPort.mode(), llmPort.realModel(),
                embeddingPort.mode());
        org.junit.jupiter.api.Assumptions.assumeTrue(
                "1".equals(System.getenv("NL2SQL_RECORD_FIXTURE")),
                "需要真实模型：设置 NL2SQL_RECORD_FIXTURE=1 才跑（20 次调用，约 1 分钟）");
        org.junit.jupiter.api.Assumptions.assumeTrue(llmPort.realModel(),
                "当前不是真实模型档（mode=" + llmPort.mode() + "），录制没有意义");

        SemanticModelAggregate model = metaRepository.load(DATASET, TENANT);
        ensureIndex(model);
        List<String> lines = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int recorded = 0;
        int refused = 0;

        for (int i = 0; i < EvalQuestions.A_BATCH.length; i++) {
            String question = EvalQuestions.A_BATCH[i];
            int qNo = i + 1;
            RecallResultVO recall = recallService.recall(question, model);
            PromptPairVO pair = promptService.build(PromptContextVO.builder()
                    .scene(PromptSceneEnumVO.ASK_IR).question(question)
                    .model(model).recall(recall).build());
            LlmResponseVO response = llmPort.complete(LlmRequestVO.json(pair.messages()));
            String content = response.getContent();

            IrParseResultVO parsed = irParsePort.parse(content);
            if (parsed.refused()) {
                // 拒答本身可能是正确答案（Q14），照录
                ObjectNode node = objectMapper.createObjectNode();
                node.put("question", question);
                node.put("unsupported", parsed.getUnsupported());
                lines.add(objectMapper.writeValueAsString(node));
                recorded++;
                refused++;
                System.out.printf("Q%02d 拒答: %s%n", qNo, parsed.getUnsupported());
                continue;
            }
            if (parsed.failed()) {
                skipped.add(String.format("Q%02d 解析失败: %s", qNo, parsed.getError()));
                continue;
            }
            IrValidateResultVO validated = validateService.validate(parsed.getIr(), model, question);
            if (!validated.executable()) {
                skipped.add(String.format("Q%02d 阻断: %s", qNo, validated.blockingSummary()));
                continue;
            }
            try {
                compileService.compile(validated.getIr(), model, SqlDialectEnumVO.MYSQL);
            } catch (RuntimeException e) {
                skipped.add(String.format("Q%02d 编译失败: %s", qNo, e.getMessage()));
                continue;
            }
            ObjectNode node = objectMapper.createObjectNode();
            node.put("question", question);
            node.put("raw", content);
            lines.add(objectMapper.writeValueAsString(node));
            recorded++;
            System.out.printf("Q%02d 已录 (promptTokens=%d cached=%d)%n",
                    qNo, response.getPromptTokens(), response.getCachedTokens());
        }

        Path output = Path.of(System.getProperty("user.dir"), OUTPUT);
        Files.createDirectories(output.getParent());
        Files.write(output, lines, StandardCharsets.UTF_8);

        System.out.printf("%n[录制结果] 共 %d 条，拒答 %d 条，跳过 %d 条 -> %s%n",
                recorded, refused, skipped.size(), output);
        skipped.forEach(s -> System.out.println("   跳过: " + s));

        // 不能"录了 0 条也算成功"：模型全挂时脚本档其实是空的，回放时每句都拒答， 而现象与"没配 Key"完全一样
        assertTrue(recorded >= 10,
                "录制条数过少（" + recorded + "），预置脚本不足以跑通主链路。跳过明细: " + skipped);
    }

    /** 录制前确认向量索引与当前 embedding 档位一致，不一致就重建。 */
    private void ensureIndex(SemanticModelAggregate model) {
        String expected = embeddingPort.mode();
        String current = null;
        try {
            current = chunkRepository.currentIndexVersion(model.getDatasetCode());
        } catch (RuntimeException e) {
            System.out.println("[索引] 读取索引版本失败，将重建: " + e.getMessage());
        }
        if (expected.equals(current)) {
            System.out.println("[索引] 已就绪 mode=" + current);
            return;
        }
        System.out.printf("[索引] 需要重建（现有=%s，期望=%s）...%n", current, expected);
        SchemaIndexResultVO result = indexService.rebuild(model, TENANT);
        System.out.printf("[索引] 重建完成 chunks=%d mode=%s%n",
                result.getChunkCount(), result.getIndexVersion());
    }
}
