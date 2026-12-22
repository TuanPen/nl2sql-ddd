package vip.changpeng.nl2sql.api.dto.admin;

import lombok.Builder;
import lombok.Data;

/** 应用配额指示（列表页右上角常驻）。 */
@Data
@Builder
public class OpenAppQuotaDTO {

    /** 已用（含停用、不含已删除） */
    private long used;

    /** 上限；{@link #unlimited} 为 true 时无意义，填 0 */
    private int quota;

    /** 不受配额约束（租户不在 sys_tenant 里，或平台视角看全部） */
    private boolean unlimited;

    /** 还能建几个；unlimited 时为 -1 */
    private long remaining;
}
