package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Locale;

/** 执行失败的类别。 */
@Getter
@AllArgsConstructor
public enum QueryErrorEnumVO {

    /** SQL 语法或对象不存在：可修 */
    SYNTAX("syntax", "SQL 语法错误", true),

    /** 超过查询超时：可尝试收窄条件 */
    TIMEOUT("timeout", "查询超时", true),

    /** 权限不足：改 SQL 无用 */
    PERMISSION("permission", "无权访问该数据", false),

    /** 连接失败：与 SQL 无关 */
    CONNECTION("connection", "数据源连接失败", false),

    /** 其他：默认不重试，宁可如实报错也不要盲目重试 */
    UNKNOWN("unknown", "查询执行失败", false),

    ;

    private final String code;

    private final String info;

    /** 是否值得回灌模型再修一次 */
    private final boolean repairable;

    public static QueryErrorEnumVO of(String code) {
        if (code == null) {
            return UNKNOWN;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (QueryErrorEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return UNKNOWN;
    }
}
