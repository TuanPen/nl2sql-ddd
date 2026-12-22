package vip.changpeng.nl2sql.domain.monitor.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 一次问答在日志里的结局， 取值与 query_log.outcome 的存量数据一致 。 */
@Getter
@AllArgsConstructor
public enum QueryLogOutcomeEnumVO {

    /** 有结果并已交付（对应接口层的 answered） */
    OK("OK", "已作答"),

    /** 查询成功但 0 行。 */
    EMPTY("EMPTY", "无数据"),

    /** 先问用户一句，本次未交付答案 */
    CLARIFY("CLARIFY", "待澄清"),

    /** 语义层覆盖不了，如实拒答 */
    REFUSED("REFUSED", "拒答"),

    /** 链路没跑成（执行报错、方言判不出） */
    FAILED("FAILED", "失败"),

    ;

    private final String code;

    private final String info;

    public static QueryLogOutcomeEnumVO of(String code) {
        if (code == null) {
            return FAILED;
        }
        for (QueryLogOutcomeEnumVO value : values()) {
            if (value.code.equalsIgnoreCase(code.trim())) {
                return value;
            }
        }
        return FAILED;
    }
}
