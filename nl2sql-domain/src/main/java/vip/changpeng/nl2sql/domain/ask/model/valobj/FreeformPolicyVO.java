package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.types.common.FreeformConstants;

/** 通道 B 的策略参数。 */
@Getter
@Builder
public class FreeformPolicyVO {

    /** 总开关。 */
    @Builder.Default
    private final boolean enabled = true;

    /** 单次提问最多几轮模型调用（含首轮），用于"网关拒绝后重来一次" */
    @Builder.Default
    private final int maxRounds = FreeformConstants.MAX_ROUNDS;

    /** 澄清轮次上限 */
    @Builder.Default
    private final int maxClarifyRounds = FreeformConstants.MAX_CLARIFY_ROUNDS;

    /** 单次澄清最多几个问题 */
    @Builder.Default
    private final int maxClarifyQuestions = FreeformConstants.MAX_CLARIFY_QUESTIONS;

    /** 可下发列数上限；超过说明召回没收敛，退回 A 的结论 */
    @Builder.Default
    private final int maxColumns = FreeformConstants.MAX_COLUMNS;

    public static FreeformPolicyVO defaults() {
        return FreeformPolicyVO.builder().build();
    }

    public int effectiveMaxRounds() {
        return maxRounds > 0 ? maxRounds : FreeformConstants.MAX_ROUNDS;
    }

    public int effectiveMaxClarifyRounds() {
        return maxClarifyRounds < 0 ? FreeformConstants.MAX_CLARIFY_ROUNDS : maxClarifyRounds;
    }

    public int effectiveMaxClarifyQuestions() {
        return maxClarifyQuestions > 0 ? maxClarifyQuestions : FreeformConstants.MAX_CLARIFY_QUESTIONS;
    }

    public int effectiveMaxColumns() {
        return maxColumns > 0 ? maxColumns : FreeformConstants.MAX_COLUMNS;
    }
}
