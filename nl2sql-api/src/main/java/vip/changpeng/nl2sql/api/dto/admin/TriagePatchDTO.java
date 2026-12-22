package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 处理状态流转入参。 */
@Data
public class TriagePatchDTO {

    /** NEW / ACKED / FIXED / IGNORED（大小写不敏感） */
    @NotBlank(message = "缺少目标状态 status")
    private String status;

    /** 处理说明；IGNORED 时必填。 */
    private String note;

    /** 修复线索（工单号 / commit / 示例 id），当线索存，不当外键 */
    private String fixRef;
}
