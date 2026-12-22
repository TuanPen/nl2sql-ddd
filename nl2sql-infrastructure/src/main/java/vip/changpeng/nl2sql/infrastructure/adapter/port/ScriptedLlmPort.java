package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.llm.adapter.port.ILlmPort;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmMessageVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmOriginEnumVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRequestVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmResponseVO;
import vip.changpeng.nl2sql.domain.llm.model.valobj.LlmRoleEnumVO;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** 预置脚本桩：按问句命中录制好的 IR，不调模型。 */
public class ScriptedLlmPort implements ILlmPort {

    private static final Logger log = LoggerFactory.getLogger(ScriptedLlmPort.class);

    public static final String MODE = "scripted";

    /** 未命中时的统一拒答，与离线桩同样的形状 */
    private static final String REFUSE_JSON =
            "{\"unsupported\":\"该问句不在预置脚本内（nl2sql.llm.provider=scripted），无法生成查询\"}";

    private static final String REFUSE_TEXT =
            "当前使用预置脚本档，只能回答脚本里录过的问句。如需完整能力，请配置 nl2sql.llm.api-key。";

    /** 归一化问句 → 预置响应正文（已是可直接返回的 JSON 字符串） */
    private final Map<String, String> scripts;

    public ScriptedLlmPort(List<String> jsonlLines, ObjectMapper objectMapper) {
        this.scripts = load(jsonlLines, objectMapper);
        log.info("LLM: 预置脚本档，已装载 {} 条问句", scripts.size());
    }

    @Override
    public LlmResponseVO complete(LlmRequestVO request) {
        String question = firstUserContent(request);
        String key = normalizeQuestion(question);
        String scripted = scripts.get(key);
        boolean hit = scripted != null;

        String content;
        if (hit) {
            content = scripted;
        } else if (request.isJsonMode()) {
            content = REFUSE_JSON;
        } else {
            content = REFUSE_TEXT;
        }
        log.debug("预置脚本响应: hit={} key={} shape={}", hit, key, request.shape());

        return LlmResponseVO.builder()
                .content(content)
                .model(MODE)
                // 命中与未命中都标 SCRIPTED：未命中的拒答同样不是模型判断出来的， 标成 STUB 会让人以为"配了 Key 只是模型拒答"
                .origin(LlmOriginEnumVO.SCRIPTED)
                .elapsedMillis(0)
                .build();
    }

    @Override
    public LlmResponseVO stream(LlmRequestVO request, Consumer<String> onChunk) {
        LlmResponseVO response = complete(request);
        onChunk.accept(response.getContent());
        return response;
    }

    @Override
    public String mode() {
        return MODE;
    }

    /** 必须显式覆盖。 */
    @Override
    public boolean realModel() {
        return false;
    }

    /** 命中数量，供启动日志与验证断言 */
    public int scriptCount() {
        return scripts.size();
    }

    // 加载与匹配

    /** 解析 jsonl：每行一条，question 必填，raw / ir / unsupported 三选一。 */
    private static Map<String, String> load(List<String> jsonlLines, ObjectMapper objectMapper) {
        Map<String, String> result = new LinkedHashMap<>();
        if (jsonlLines == null || jsonlLines.isEmpty()) {
            log.warn("预置脚本为空：所有问句都会返回 unsupported");
            return result;
        }
        int lineNo = 0;
        for (String rawLine : jsonlLines) {
            lineNo++;
            String line = rawLine == null ? "" : rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            try {
                JsonNode node = objectMapper.readTree(line);
                String question = node.path("question").asText("");
                if (question.isBlank()) {
                    log.warn("预置脚本第 {} 行缺少 question，已跳过", lineNo);
                    continue;
                }
                String response;
                if (node.hasNonNull("raw")) {
                    response = node.get("raw").asText("");
                } else if (node.has("unsupported")) {
                    response = objectMapper.writeValueAsString(
                            Map.of("unsupported", node.path("unsupported").asText("")));
                } else if (node.has("ir")) {
                    response = objectMapper.writeValueAsString(node.get("ir"));
                } else {
                    log.warn("预置脚本第 {} 行没有 raw / ir / unsupported，已跳过", lineNo);
                    continue;
                }
                if (response.isBlank()) {
                    log.warn("预置脚本第 {} 行响应为空，已跳过", lineNo);
                    continue;
                }
                result.put(normalizeQuestion(question), response);
            } catch (Exception e) {
                log.warn("预置脚本第 {} 行解析失败，已跳过: {}", lineNo, e.getMessage());
            }
        }
        return result;
    }

    /** 问句归一化：剥掉 prompt 包装、去空白、去尾部标点、统一小写。 */
    static String normalizeQuestion(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw;
        int mark = indexOfQuestionMark(text);
        if (mark >= 0) {
            text = text.substring(mark);
        }
        int newline = text.indexOf('\n');
        if (newline >= 0) {
            text = text.substring(0, newline);
        }
        text = text.replaceAll("\\s+", "");
        text = text.replaceAll("[?？。.!！,，、；;：:]+$", "");
        return text.toLowerCase(Locale.ROOT);
    }

    /** 找 "问题：" / "问题:" 之后的位置；没有则返回 -1（脚本里存的是裸问句） */
    private static int indexOfQuestionMark(String text) {
        int full = text.indexOf("问题：");
        if (full >= 0) {
            return full + "问题：".length();
        }
        int half = text.indexOf("问题:");
        return half >= 0 ? half + "问题:".length() : -1;
    }

    /** 取首轮用户消息。 */
    private static String firstUserContent(LlmRequestVO request) {
        if (request == null || request.getMessages() == null) {
            return "";
        }
        for (LlmMessageVO message : request.getMessages()) {
            if (LlmRoleEnumVO.USER == message.getRole()) {
                return message.getContent();
            }
        }
        return "";
    }
}
