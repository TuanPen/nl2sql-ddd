package vip.changpeng.nl2sql.domain.ask.model.valobj;

import lombok.Builder;
import lombok.Getter;
import vip.changpeng.nl2sql.domain.sqlgen.model.valobj.IrValidateResultVO;

/** 一次自愈尝试的结果：改完的 IR、跑了多少轮、花了多少 token。 */
@Getter
@Builder
public class SelfHealResultVO {

    /** 最后一轮的校验结果；自愈没发生过时为 null */
    private final IrValidateResultVO validated;

    /** 自愈过程消耗的 token（所有轮次之和） */
    private final LlmUsageVO usage;

    /** 实际调用模型的轮数；0 表示没有尝试自愈 */
    private final int rounds;

    public boolean attempted() {
        return rounds > 0;
    }

    public boolean executable() {
        return validated != null && validated.executable();
    }

    /** 尝试过且最终可执行 */
    public boolean succeeded() {
        return attempted() && executable();
    }

    public IrValidateResultVO validatedOr(IrValidateResultVO fallback) {
        return validated == null ? fallback : validated;
    }
}
