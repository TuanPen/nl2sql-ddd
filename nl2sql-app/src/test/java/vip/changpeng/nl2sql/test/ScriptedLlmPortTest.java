package vip.changpeng.nl2sql.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.infrastructure.adapter.port.ScriptedLlmPort;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 预置脚本桩的行为约束。 */
class ScriptedLlmPortTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("命中预置问句，返回录制时的原始输出")
    void hitReturnsScriptedIr() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}");

        LlmResponseVO response = port.complete(jsonOf("今年的销售总额是多少"));

        assertEquals("{\"metric\":\"x\"}", response.getContent());
        assertEquals(LlmOriginEnumVO.SCRIPTED, response.getOrigin());
        assertEquals(ScriptedLlmPort.MODE, port.mode());
    }

    @Test
    @DisplayName("user 段带 prompt 包装与日期也能命中裸问句")
    void matchesWrappedUserContent() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}");

        // 真实请求的 user 段长这样，直接拿整段去比裸问句永远匹配不上
        String wrapped = "问题：今年的销售总额是多少\n今天是 2026-11-06，相对时间请换算成具体日期。";
        LlmResponseVO response = port.complete(jsonOf(wrapped));

        assertEquals("{\"metric\":\"x\"}", response.getContent());
    }

    @Test
    @DisplayName("空白、尾部标点、大小写不影响匹配")
    void normalizationToleratesNoise() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}");

        assertEquals("{\"metric\":\"x\"}",
                port.complete(jsonOf(" 今年 的销售总额 是多少？ ")).getContent());
    }

    @Test
    @DisplayName("未命中返回 unsupported，不借用相似问句的答案")
    void missRefusesInsteadOfGuessing() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}");

        // 与预置问句高度相似但语义不同：模糊匹配会错命中，从而给出错误的 IR
        LlmResponseVO response = port.complete(jsonOf("去年的销售总额是多少"));

        assertTrue(response.getContent().contains("unsupported"), "未命中必须拒答");
        assertEquals(LlmOriginEnumVO.SCRIPTED, response.getOrigin());
    }

    @Test
    @DisplayName("realModel 恒 false，避免启用通道 B 与自愈")
    void neverClaimsToBeRealModel() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年卖了多少货\",\"raw\":\"{}\"}");

        // 接口默认实现按 mode 前缀判断，scripted 不以 offline 开头会被误判成真实模型
        assertFalse(port.realModel());
    }

    @Test
    @DisplayName("多轮对话取首轮 user，不被自愈的错误说明带偏")
    void usesFirstUserMessage() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}");

        List<LlmMessageVO> messages = new ArrayList<>();
        messages.add(LlmMessageVO.system("system"));
        messages.add(LlmMessageVO.user("问题：今年的销售总额是多少\n今天是 2026-11-06，相对时间请换算成具体日期。"));
        messages.add(LlmMessageVO.assistant("{\"metric\":\"x\"}"));
        messages.add(LlmMessageVO.user("【你上一次的输出被判为不可执行】\n- 字段不存在"));
        LlmResponseVO response = port.complete(
                LlmRequestVO.builder().messages(messages).jsonMode(true).build());

        assertTrue(response.getContent().startsWith("{"), "首轮 user 命中后应返回预置 IR");
    }

    @Test
    @DisplayName("坏行跳过，不影响其余条目")
    void badLinesAreSkipped() {
        ScriptedLlmPort port = portOf(
                "{\"question\":\"今年的销售总额是多少\",\"raw\":\"{\\\"metric\\\":\\\"x\\\"}\"}",
                "这不是 JSON",
                "{\"question\":\"\"}",
                "{\"question\":\"没有响应字段的问句\"}");

        assertEquals(1, port.scriptCount());
        assertEquals("{\"metric\":\"x\"}", port.complete(jsonOf("今年的销售总额是多少")).getContent());
    }

    @Test
    @DisplayName("仓库里的 fixture 可加载，且只有拒答条目没有 raw")
    void loadsBundledFixture() throws Exception {
        ScriptedLlmPort port = new ScriptedLlmPort(readFixture(), objectMapper);

        // 18 条：20 题里两条多表 JOIN 的没录上（校验或编译没过），录制器会打印跳过原因
        assertTrue(port.scriptCount() >= 15, "fixture 条目过少: " + port.scriptCount());

        // 应有答得出来的问句
        assertTrue(port.complete(jsonOf("今年的销售总额是多少")).getContent().contains("metric"));

        // 人工标注为"应拒答"的那条，回放必须仍是拒答
        assertTrue(port.complete(jsonOf("各个行业的客户数量分别是多少")).getContent().contains("unsupported"));
    }

    private List<String> readFixture() throws Exception {
        ClassPathResource resource = new ClassPathResource("scripted/ir-cases.jsonl");
        assertTrue(resource.exists(), "fixture 不在 classpath: scripted/ir-cases.jsonl");
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        }
    }

    private ScriptedLlmPort portOf(String... lines) {
        return new ScriptedLlmPort(List.of(lines), objectMapper);
    }

    private LlmRequestVO jsonOf(String question) {
        return LlmRequestVO.json(List.of(
                LlmMessageVO.system("system"),
                LlmMessageVO.user(question)));
    }
}
