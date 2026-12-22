package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 租户启停请求体。 */
@Data
public class TenantStatusDTO {

    /** 0 正常 / 1 停用。 */
    @NotBlank(message = "状态不能为空：0（正常）/ 1（停用）")
    private String status;
}
