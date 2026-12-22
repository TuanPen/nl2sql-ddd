package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/** 通道 B 输出的解析结果。 */
@Getter
@AllArgsConstructor
public class FreeformParseResultVO {

    /** 解析出的产物；失败时为 null */
    private final FreeformSqlVO value;

    /** 解析失败的原因，回灌给模型让它改格式 */
    private final String error;

    /** 模型原始输出，重试时原样回放给它看 */
    private final String raw;

    public static FreeformParseResultVO of(FreeformSqlVO value, String raw) {
        return new FreeformParseResultVO(value, null, raw);
    }

    public static FreeformParseResultVO failed(String error, String raw) {
        return new FreeformParseResultVO(null, error, raw);
    }

    public boolean ok() {
        return value != null;
    }

    public boolean failed() {
        return value == null;
    }

    /** 失败原因；成功时为 null。 */
    public String errorText() {
        return StringUtils.defaultIfBlank(error, null);
    }
}
