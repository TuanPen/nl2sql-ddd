package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 答案由哪条通道产出。 */
@Getter
@AllArgsConstructor
public enum AskChannelEnumVO {

    /** 没有产出，或还没轮到任何一条通道 */
    NONE("none", "未产出"),

    /** 通道 A：语义层指标 + 编译器 */
    IR("ir", "语义层指标"),

    /** 通道 B：模型直写 SQL */
    FREEFORM("freeform", "模型直写 SQL"),

    ;

    private final String code;

    private final String info;

    /** 存储里回读的通道码 → 枚举。 */
    public static AskChannelEnumVO ofCode(String code) {
        for (AskChannelEnumVO value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return IR;
    }
}
