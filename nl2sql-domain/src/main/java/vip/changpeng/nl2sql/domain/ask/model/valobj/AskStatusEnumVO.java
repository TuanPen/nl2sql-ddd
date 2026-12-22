package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 一次问答的最终结局。 */
@Getter
@AllArgsConstructor
public enum AskStatusEnumVO {

    /** 有数据可交付 */
    ANSWERED("answered", "已作答"),

    /** 查询成功但没有数据；这是答案，不是故障 */
    EMPTY("empty", "查询成功但无数据"),

    /** 需要用户补充一句才能继续 */
    CLARIFY("clarify", "需要澄清"),

    /** 语义层覆盖不了，如实拒答 */
    REFUSED("refused", "无法回答"),

    /** 两条通道都没跑成 */
    FAILED("failed", "执行失败"),

    /** 只生成了计划，等用户确认后才执行（preview 路径）。 */
    PREVIEW("preview", "计划已生成，待确认执行"),

    ;

    private final String code;

    private final String info;
}
