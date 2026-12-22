package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.ask.adapter.port.IFreeformParsePort;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformClarifyVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformParseResultVO;
import vip.changpeng.nl2sql.domain.ask.model.valobj.FreeformSqlVO;
import vip.changpeng.nl2sql.types.common.FreeformConstants;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用 Jackson 解析通道 B 的输出。 */
public class JacksonFreeformParsePort implements IFreeformParsePort {

    private static final Logger log = LoggerFactory.getLogger(JacksonFreeformParsePort.class);

    /** 原始输出进日志与重试上下文的截断长度 */
    private static final int RAW_KEEP = 1200;

    private final ObjectMapper objectMapper;

    public JacksonFreeformParsePort(ObjectMapper objectMapper) {
        // 复制一份再改配置：直接改注入的 ObjectMapper 会影响全局序列化行为
        this.objectMapper = objectMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Override
    public FreeformParseResultVO parse(String raw) {
        String text = normalize(raw);
        if (text.isEmpty()) {
            return FreeformParseResultVO.failed("模型输出为空", "");
        }
        JsonNode node = readTree(text);
        if (node == null || !node.isObject()) {
            return FreeformParseResultVO.failed("模型输出不是 JSON 对象", keep(raw));
        }

        String sql = textOf(node, "sql");
        String refuse = textOf(node, "refuse");
        List<FreeformClarifyVO> clarify = clarifyOf(node);

        FreeformSqlVO value;
        if (sql != null) {
            value = FreeformSqlVO.builder()
                    .reasoning(textOf(node, "reasoning"))
                    .sql(sql)
                    .tablesUsed(listOf(node, "tables_used", "tablesUsed"))
                    .assumptions(listOf(node, "assumptions"))
                    .labels(mapOf(node, "labels"))
                    .dimensions(listOf(node, "dimensions"))
                    .build();
        } else if (refuse != null) {
            value = FreeformSqlVO.builder()
                    .reasoning(textOf(node, "reasoning"))
                    .refuse(refuse)
                    .build();
        } else if (!clarify.isEmpty()) {
            value = FreeformSqlVO.builder()
                    .reasoning(textOf(node, "reasoning"))
                    .clarify(clarify)
                    .build();
        } else {
            // 三种形状一个都没给：这是真的失败，值得回灌让它重写
            return FreeformParseResultVO.failed(
                    "既没有 sql，也没有 clarify 或 refuse", keep(raw));
        }
        log.debug("通道 B 解析成功: {}", value.shape());
        return FreeformParseResultVO.of(value, keep(raw));
    }

    /** 剥代码块、取最外层花括号之间的内容 */
    private String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        int fence = text.indexOf("```");
        if (fence >= 0) {
            int start = text.indexOf('\n', fence);
            int end = text.lastIndexOf("```");
            if (start > 0 && end > start) {
                text = text.substring(start + 1, end).trim();
            }
        }
        int open = text.indexOf('{');
        int close = text.lastIndexOf('}');
        if (open >= 0 && close > open) {
            text = text.substring(open, close + 1);
        }
        return text.trim();
    }

    private JsonNode readTree(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (Exception e) {
            log.debug("通道 B 输出解析失败: {}", e.getMessage());
            return null;
        }
    }

    /** 读 clarify 数组。 */
    private List<FreeformClarifyVO> clarifyOf(JsonNode node) {
        JsonNode array = node.get("clarify");
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<FreeformClarifyVO> out = new ArrayList<>();
        int index = 0;
        for (JsonNode item : array) {
            if (item == null || !item.isObject()) {
                continue;
            }
            index++;
            String question = textOf(item, "question");
            if (question == null) {
                question = textOf(item, "text");
            }
            if (question == null) {
                continue;
            }
            String id = textOf(item, "id");
            out.add(FreeformClarifyVO.builder()
                    .id(id == null ? "q" + index : id)
                    .question(question)
                    .options(listOf(item, "options"))
                    .allowFreeText(boolOf(item, "allow_free_text", "allowFreeText"))
                    .build());
            if (out.size() >= FreeformConstants.MAX_CLARIFY_QUESTIONS) {
                break;
            }
        }
        return out;
    }

    private boolean boolOf(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && value.isBoolean()) {
                return value.asBoolean();
            }
        }
        // 缺省允许自由输入：业务词太专时，硬给选项反而把用户逼到"其他"里
        return true;
    }

    private String textOf(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private Map<String, String> mapOf(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isObject()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        var it = value.fields();
        while (it.hasNext()) {
            var entry = it.next();
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            JsonNode label = entry.getValue();
            if (key.isEmpty() || label == null || !label.isTextual() || label.asText().isBlank()) {
                continue;
            }
            out.put(key, label.asText().trim());
        }
        return out;
    }

    private List<String> listOf(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || !value.isArray()) {
                continue;
            }
            List<String> out = new ArrayList<>();
            for (JsonNode item : value) {
                if (item != null && item.isValueNode() && !item.asText().isBlank()) {
                    out.add(item.asText().trim());
                }
            }
            return out;
        }
        return List.of();
    }

    private String keep(String raw) {
        if (raw == null) {
            return "";
        }
        String flat = raw.trim();
        return flat.length() <= RAW_KEEP ? flat : flat.substring(0, RAW_KEEP) + "...";
    }
}
