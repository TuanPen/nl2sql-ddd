package vip.changpeng.nl2sql.domain.llm.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 提示词场景。 */
@Getter
@AllArgsConstructor
public enum PromptSceneEnumVO {

    /** 通道 A：自然语言 → 查询 IR（结构化 JSON） */
    ASK_IR("ask_ir", "生成查询 IR"),

    /** 通道 B：自然语言 → 单条只读 SQL（仅真实模型可用） */
    FREEFORM_SQL("freeform_sql", "直写 SQL"),

    /** 自愈：把上一次的报错回灌，要求只改错的地方 */
    HEAL("heal", "按报错重写"),

    /** 作答：把结果表翻译成一句人话 */
    ANSWER("answer", "结果作答"),

    /** 澄清：召回置信不足或指标歧义时，向用户反问 */
    CLARIFY("clarify", "要求澄清"),

    ;

    private final String code;

    private final String info;
}
