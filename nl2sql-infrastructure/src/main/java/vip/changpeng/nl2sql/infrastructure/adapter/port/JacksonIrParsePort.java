package vip.changpeng.nl2sql.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vip.changpeng.nl2sql.domain.sqlgen.adapter.port.IIrParsePort;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrParseResultVO;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.QueryIRVO;

/** 用 Jackson 解析模型输出的 IR。 */
public class JacksonIrParsePort implements IIrParsePort {

    private static final Logger log = LoggerFactory.getLogger(JacksonIrParsePort.class);

    /** 原始输出进日志与自愈上下文的截断长度 */
    private static final int RAW_KEEP = 1200;

    private final ObjectMapper objectMapper;

    public JacksonIrParsePort(ObjectMapper objectMapper) {
        // 复制一份再改配置：直接改注入的 ObjectMapper 会影响全局序列化行为
        this.objectMapper = objectMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Override
    public IrParseResultVO parse(String raw) {
        String text = normalize(raw);
        if (text.isEmpty()) {
            return IrParseResultVO.failed("模型输出为空", "");
        }

        JsonNode node = readTree(text);
        if (node == null || !node.isObject()) {
            return IrParseResultVO.failed("模型输出不是 JSON 对象", keep(raw));
        }

        // 拒答优先判断：模型有时会把 unsupported 和一个空 metric 一起返回
        JsonNode unsupported = node.get("unsupported");
        if (unsupported != null && !unsupported.isNull()) {
            return IrParseResultVO.refused(unsupported.asText(""), keep(raw));
        }

        try {
            ObjectNode object = (ObjectNode) node;
            QueryIRVO ir = objectMapper.treeToValue(object, QueryIRVO.class);
            if (ir == null) {
                return IrParseResultVO.failed("解析结果为空对象", keep(raw));
            }
            log.debug("IR 解析成功: metric={} metrics={} dims={} filters={}",
                    ir.getMetric(),
                    ir.getMetrics() == null ? 0 : ir.getMetrics().size(),
                    ir.getDimensions() == null ? 0 : ir.getDimensions().size(),
                    ir.getFilters() == null ? 0 : ir.getFilters().size());
            return IrParseResultVO.of(ir, keep(raw));
        } catch (Exception e) {
            // 字段类型不对（limit 给了 "abc"）走到这里：交给自愈把问题回灌模型
            return IrParseResultVO.failed("IR 结构不合法: " + e.getMessage(), keep(raw));
        }
    }

    /** 剥代码块、取最外层花括号之间的内容。 */
    private String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        int fence = text.indexOf("```");
        if (fence >= 0) {
            // json\n{...}\n → 取围栏之间的内容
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
            log.debug("模型输出解析失败: {}", e.getMessage());
            return null;
        }
    }

    private String keep(String raw) {
        if (raw == null) {
            return "";
        }
        String flat = raw.trim();
        return flat.length() <= RAW_KEEP ? flat : flat.substring(0, RAW_KEEP) + "...";
    }
}
