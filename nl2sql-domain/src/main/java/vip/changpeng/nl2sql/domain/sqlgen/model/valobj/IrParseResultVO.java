package vip.changpeng.nl2sql.domain.sqlgen.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/** 模型输出 → IR 的解析结果。 */
@Getter
@AllArgsConstructor
public class IrParseResultVO {

    /** 解析出的 IR；拒答或解析失败时为 null */
    private final QueryIRVO ir;

    /** 模型明确拒答时给出原因（{@code {"unsupported": "..."}} 的原文） */
    private final String unsupported;

    /** 解析失败的原因，进日志与自愈提示 */
    private final String error;

    /** 模型原始输出，自愈时要原样回灌给模型看它自己写了什么 */
    private final String raw;

    public static IrParseResultVO of(QueryIRVO ir, String raw) {
        return new IrParseResultVO(ir, null, null, raw);
    }

    public static IrParseResultVO refused(String reason, String raw) {
        return new IrParseResultVO(null, StringUtils.isBlank(reason) ? "模型拒绝回答" : reason, null, raw);
    }

    public static IrParseResultVO failed(String error, String raw) {
        return new IrParseResultVO(null, null, error, raw);
    }

    public boolean hasIr() {
        return ir != null;
    }

    public boolean refused() {
        return StringUtils.isNotBlank(unsupported);
    }

    public boolean failed() {
        return ir == null && !refused();
    }
}
