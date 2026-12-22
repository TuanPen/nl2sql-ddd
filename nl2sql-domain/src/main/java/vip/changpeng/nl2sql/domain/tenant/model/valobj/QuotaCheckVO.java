package vip.changpeng.nl2sql.domain.tenant.model.valobj;

import lombok.Builder;
import lombok.Getter;

/** 一次配额判定的输入：上限、已用、还差多少。 */
@Getter
@Builder
public class QuotaCheckVO {

    /** 配额种类，用于报错文案与日志（"数据源" / "数据集" / "开放应用"） */
    private final String what;

    /** 上限；{@link #unlimited} 为 true 时无意义 */
    private final int limit;

    /** 已用数量（含停用、不含已删除） */
    private final int used;

    /** 该租户不受配额约束。 */
    private final boolean unlimited;

    /** 还能建几个；{@link #unlimited} 时返回 Integer */
    public int remaining() {
        return unlimited ? Integer.MAX_VALUE : Math.max(0, limit - used);
    }

    /** 是否已经到顶。 */
    public boolean exhausted() {
        return !unlimited && used >= limit;
    }

    /** 超限时的说明文案。 */
    public String hint() {
        return what + "配额已满：已用 " + used + " 个，上限 " + limit
                + " 个。如需更多请联系平台调整该租户配额";
    }
}
