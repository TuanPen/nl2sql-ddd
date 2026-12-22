package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 通道 B 一轮调用的结果状态。 */
@Getter
@AllArgsConstructor
public enum FreeformStatusEnumVO {

    /** 没走这条路：未启用、召回不足、列太多、轮次用尽仍无可执行产出 */
    SKIPPED("skipped", "未使用通道 B"),

    /** 产出了一条过了网关的 SQL */
    SQL("sql", "已生成 SQL"),

    /** 这一轮故意不出 SQL，向用户反问 */
    CLARIFY("clarify", "需要澄清"),

    /** 模型明确表示缺表或缺列 */
    REFUSE("refuse", "无法生成"),

    /** 试过了，但重试轮次用尽仍没有可执行产出 */
    FAILED("failed", "生成失败"),

    ;

    private final String code;

    private final String info;
}
