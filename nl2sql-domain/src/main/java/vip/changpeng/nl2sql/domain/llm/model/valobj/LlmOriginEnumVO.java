package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 这次响应是谁产出的：真实模型还是离线桩。 */
@Getter
@AllArgsConstructor
public enum LlmOriginEnumVO {

    /** 真实模型产出 */
    REAL("real", "真实模型"),

    /** 离线桩 / 预置脚本产出，不代表模型能力 */
    STUB("stub", "离线桩"),

    /** 预置脚本命中：IR 来自录制好的 fixture，不是本次模型推理的结果。 */
    SCRIPTED("scripted", "预置脚本"),

    ;

    private final String code;

    private final String info;
}
