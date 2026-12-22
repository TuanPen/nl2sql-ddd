package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 提示词布局：召回相关的内容放在哪一段。 */
@Getter
@AllArgsConstructor
public enum PromptLayoutEnumVO {

    /** 指标与字段在系统段 */
    LEGACY("legacy", "系统段含数据"),

    /** 指标与字段在用户段 */
    SPLIT("split", "系统段只含规则"),

    ;

    private final String code;

    private final String info;

    public static PromptLayoutEnumVO of(String code) {
        if (code == null) {
            return LEGACY;
        }
        String normalized = code.trim().toLowerCase(java.util.Locale.ROOT);
        for (PromptLayoutEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return LEGACY;
    }
}
