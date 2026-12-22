package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Locale;

/** 对话角色。 */
@Getter
@AllArgsConstructor
public enum LlmRoleEnumVO {

    /** 系统提示：同一数据集内恒定不变，是缓存前缀的主体 */
    SYSTEM("system", "系统提示"),

    /** 用户轮：问题、当天日期、上一轮的错误反馈都放这里 */
    USER("user", "用户"),

    /** 模型上一轮的输出，仅用于「报错后让它看着自己的输出改」的多轮修复 */
    ASSISTANT("assistant", "模型"),

    ;

    private final String code;

    private final String info;

    public static LlmRoleEnumVO getByCode(String code) {
        if (code == null) {
            return null;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (LlmRoleEnumVO value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
