package vip.changpeng.nl2sql.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 启用 / 停用的请求体。 */
@Data
public class OpenAppStatusDTO {

    /** 0 启用 / 1 停用。 */
    @NotBlank(message = "状态不能为空：0（启用）/ 1（停用）")
    private String status;
}
