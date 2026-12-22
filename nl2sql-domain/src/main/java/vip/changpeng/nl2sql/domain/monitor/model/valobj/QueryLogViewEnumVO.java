package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.Locale;

/** 管理台看问句日志的两个视角。 */
@Getter
@AllArgsConstructor
public enum QueryLogViewEnumVO {

    /** 被质疑：存在负面判断的日志 */
    QUESTIONED("QUESTIONED", "被质疑"),

    /** 系统失败：outcome 非 OK 的日志 */
    FAILED("FAILED", "系统失败");

    private final String code;

    private final String info;

    /** 严格解析入参：不认识就返回 null，由调用方报 400。 */
    public static QueryLogViewEnumVO of(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (QueryLogViewEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
