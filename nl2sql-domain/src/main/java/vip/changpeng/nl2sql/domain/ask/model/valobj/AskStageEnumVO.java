package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 一次问答走过的阶段， 这些编码是对外契约 ：SSE 的 stage 帧按它分支， 前端进度条与"已跳过模型调用"的徽标都读它。 */
@Getter
@AllArgsConstructor
public enum AskStageEnumVO {

    /** 读取语义计划缓存；命中时后面的 recall 不会发生 */
    CACHE("cache", "读取计划缓存"),

    /** 召回语义层（表/列/指标） */
    RECALL("recall", "召回语义层"),

    /** 问句理解成 IR */
    IR("ir", "理解问句"),

    /** IR 校验 */
    VALIDATE("validate", "校验计划"),

    /** 编译/生成 SQL */
    SQL("sql", "生成 SQL"),

    /** 结果（仍是 stage 帧，不是独立事件） */
    RESULT("result", "结果"),

    ;

    private final String code;

    private final String info;

    public static AskStageEnumVO getByCode(String code) {
        if (code == null) {
            return null;
        }
        for (AskStageEnumVO value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return null;
    }
}
